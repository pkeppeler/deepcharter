package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.github.pkeppeler.deepcharter.DeepCharter;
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
    /** Ticks between two puffs of what stands in for its body. */
    private static final int SHOWN_TICKS = 5;
    /** Ticks for which what rang once is gone to, so that one that ends between two strikes is not missed. */
    private static final int REMEMBERED_TICKS = 100;
    private static final Identifier FIRST_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_great_listener");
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
        final Vec3 foot;
        /** Where it hangs over, about to strike; null while it does not. */
        @Nullable
        Vec3 over;

        /** Ticks until it strikes there. */
        int lifts;
        /** Ticks that it stays folded. */
        int folded;
        /** Ticks that its node stays shut. */
        int shut;
        /** Ticks until the charge on its node goes off; 0 for none. */
        int fuse;

        Leg(BlockPos foot) {
            this.foot = Vec3.atBottomCenterOf(foot);
        }

        Vec3 node() {
            return foot.add(0, GreatListenerTuning.DEFAULT.legs().nodeUp(), 0);
        }

        boolean stands() {
            return folded == 0 && over == null;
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
    /** Strikes since it woke, so that of several noises none is left out. */
    private int strikes;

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

    GreatListenerFight(LairData.Lair lair) {
        this.lair = lair;
        this.middle = Vec3.atBottomCenterOf(lair.middle().pos());
        this.legs = lair.feet().stream().map(Leg::new).toList();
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
        GreatListenerTuning tuning = GreatListenerTuning.DEFAULT;
        if (phase == Phase.LEAVES) {
            return ++since < tuning.will().leaveTicks();
        }
        List<ServerPlayer> crew = crew(level);
        if (crew.isEmpty()) {
            return ++empty < tuning.will().sleepTicks();
        }
        if (empty > 0) {
            // They have come back, or the server has: it warns again before it does anything.
            empty = 0;
            begin(Phase.WARNS);
        }
        count(level, crew);
        teach(level, crew);
        if (phase == Phase.WARNS) {
            if (since == 0) {
                GreatListenerSound.wakes(level, middle.add(0, tuning.lair().height() / 2.0, 0));
            }
            if (since % TICKS_PER_SECOND == 0) {
                Component line = Component.translatable(
                        "creature.deepcharter.great_listener_warns",
                        Math.ceilDiv(tuning.legs().warnTicks() - since, TICKS_PER_SECOND));
                crew.forEach(player -> tell(player, line));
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
            leg.fuse = 0;
            leg.shut = 0;
        }
    }

    private void listen(ServerLevel level, List<ServerPlayer> crew) {
        GreatListenerTuning.Legs tuning = GreatListenerTuning.DEFAULT.legs();
        List<PodEntity> working = BossCrew.aboard(crew)
                .filter(pod -> BossCrew.isMinded(pod) && isWorking(pod))
                .toList();
        BossCrew.aboard(crew).forEach(pod -> before.put(pod.getUUID(), pod.position()));
        List<Vec3> noises = noises(level, working);
        quiet = noises.isEmpty() ? quiet + 1 : 0;
        for (PodEntity pod : working) {
            shut(pod.position());
        }
        for (Leg leg : legs) {
            leg.folded = Math.max(0, leg.folded - 1);
            leg.shut = Math.max(0, leg.shut - 1);
            if (leg.fuse > 0 && --leg.fuse == 0) {
                blown(level, leg);
                if (phase != Phase.LISTENS) {
                    return;
                }
            }
        }
        carry(level);
        if (stunned > 0) {
            stunned--;
        } else {
            boolean wasDown = isDown();
            down = quiet < tuning.quietTicks() ? Math.min(tuning.downTicks(), down + 1) : Math.max(0, down - 1);
            if (isDown() && !wasDown) {
                legs.stream()
                        .filter(Leg::stands)
                        .forEach(leg -> GreatListenerSound.stands(level, leg.foot));
            }
            strikes(level, crew, noises);
        }
        if (since % SHOWN_TICKS == 0) {
            show(level);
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
     * What rings in the lair. While a decoy sounds within reach it hears nothing else, as the small ones; one that lies
     * outside its lair it does not go to either.
     */
    private List<Vec3> noises(ServerLevel level, List<PodEntity> working) {
        long now = level.getGameTime();
        Vec3 decoy = DrawSources.noiseTarget(level, middle, middle);
        if (decoy != middle) {
            return covers(decoy) ? List.of(decoy) : List.of();
        }
        List<Vec3> noises = new ArrayList<>();
        working.forEach(pod -> noises.add(pod.position()));
        Rings.heard(level, middle, 1).map(Rings.Ring::at).filter(this::covers).ifPresent(at -> remember(at, now));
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

    /** The legs that hang over a place come down on it, and when none does the next lift. */
    private void strikes(ServerLevel level, List<ServerPlayer> crew, List<Vec3> noises) {
        GreatListenerTuning.Strike tuning = GreatListenerTuning.DEFAULT.strike();
        boolean lifted = false;
        for (Leg leg : legs) {
            if (leg.over != null) {
                lifted = true;
                if (--leg.lifts <= 0) {
                    strike(level, crew, leg.over);
                    leg.over = null;
                    rest = tuning.restTicks();
                }
            }
        }
        if (lifted || rest > 0) {
            rest = Math.max(0, rest - 1);
            return;
        }
        if (!isDown() || noises.isEmpty()) {
            return;
        }
        int most = Math.clamp(BossCrew.aboard(crew).count(), 1, tuning.most());
        for (int i = 0; i < Math.min(most, noises.size()); i++) {
            Vec3 at = noises.get(Math.floorMod(strikes + i, noises.size()));
            // One with a charge on it stays: a crew's work is not carried off.
            legs.stream()
                    .filter(leg -> leg.stands() && leg.fuse == 0)
                    .min(Comparator.comparingDouble(leg -> leg.foot.distanceToSqr(at)))
                    .ifPresent(leg -> {
                        leg.over = at;
                        leg.lifts = tuning.liftTicks();
                        GreatListenerSound.lifts(level, at);
                        crew.stream()
                                .filter(player -> player.position().closerThan(at, tuning.radius() + 2))
                                .forEach(player -> tell(player, line("lifts")));
                    });
        }
        strikes++;
    }

    private void strike(ServerLevel level, List<ServerPlayer> crew, Vec3 at) {
        GreatListenerTuning.Strike tuning = GreatListenerTuning.DEFAULT.strike();
        GreatListenerSound.strikes(level, at);
        level.sendParticles(crystal(), at.x, at.y + 0.5, at.z, 80, tuning.radius() / 2, 0.5, tuning.radius() / 2, 0.2);
        rang.removeIf(noise -> noise.at().closerThan(at, tuning.radius()));
        if (DrawSources.isSounding(level, at) && decoys.merge(at, 1, Integer::sum) >= tuning.decoy()) {
            DrawSources.removeDecoy(level, at);
            decoys.remove(at);
        }
        List<Shoved> thrown = new ArrayList<>(shoved);
        for (PodEntity pod : BossCrew.aboard(crew).toList()) {
            if (isUnder(at, pod.getBoundingBox())) {
                HullLosses.take(pod, HullCause.GREAT_LISTENER, pod.maxHull() * tuning.hullShare());
                thrown.add(new Shoved(pod, aside(at, pod.position()).scale(tuning.shove()), tuning.shoveTicks()));
            }
        }
        shoved = thrown;
        for (ServerPlayer player : crew) {
            if (!OnFoot.is(player) || !isUnder(at, player.getBoundingBox())) {
                continue;
            }
            DamageSource source = new DamageSource(
                    level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(STRIKES), at);
            player.hurtServer(level, source, tuning.damage());
            Vec3 by = aside(at, player.position()).scale(tuning.shove());
            player.setDeltaMovement(by.x, by.equals(Vec3.ZERO) ? 0 : 0.2, by.z);
            player.connection.send(new ClientboundSetEntityMotionPacket(player));
            tell(player, line("strikes_foot"));
        }
    }

    private static boolean isUnder(Vec3 at, AABB body) {
        double radius = GreatListenerTuning.DEFAULT.strike().radius();
        return at.distanceToSqr(body.getCenter()) <= radius * radius
                || body.distanceToSqr(at) <= (radius - 1) * (radius - 1);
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

    /** Carries on the pods that a strike has thrown, until rock or the edge of the floor stops them. */
    private void carry(ServerLevel level) {
        List<Shoved> left = new ArrayList<>();
        for (Shoved one : shoved) {
            Vec3 to = one.pod().position().add(one.by());
            if (!one.pod().isRemoved()
                    && Math.hypot(to.x - middle.x, to.z - middle.z)
                            < GreatListenerTuning.DEFAULT.lair().radius() - 2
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

    /** Whoever holds a charge before a node that stands sets it there, if the node is open. */
    Planted plant(ServerPlayer player) {
        if (phase != Phase.LISTENS || !BossCrew.fights(player) || !covers(player.position())) {
            return Planted.NONE;
        }
        Optional<Leg> aimed = aimed(player);
        if (aimed.isEmpty()) {
            return Planted.NONE;
        }
        Leg leg = aimed.get();
        if (!isDown() || !leg.stands()) {
            tell(player, line("no_node"));
            return Planted.REFUSED;
        }
        if (leg.fuse > 0) {
            tell(player, line("node_taken"));
            return Planted.REFUSED;
        }
        if (leg.shut > 0 && stunned == 0) {
            tell(player, line("node_shut"));
            return Planted.REFUSED;
        }
        leg.fuse = GreatListenerTuning.DEFAULT.legs().fuseTicks();
        GreatListenerSound.set(player.level(), leg.node());
        tell(
                player,
                Component.translatable(
                        "creature.deepcharter.great_listener_set", Math.ceilDiv(leg.fuse, TICKS_PER_SECOND)));
        return Planted.SET;
    }

    /** The leg whose node {@code player} looks at within reach, with no block before it. */
    private Optional<Leg> aimed(ServerPlayer player) {
        double half = GreatListenerTuning.DEFAULT.legs().nodeSize() / 2;
        Vec3 eye = player.getEyePosition();
        double reach = player.blockInteractionRange();
        Vec3 to = eye.add(player.getLookAngle().scale(reach));
        double wall = player.pick(reach, 1f, false).getLocation().distanceToSqr(eye);
        return legs.stream()
                .filter(leg -> leg.folded == 0)
                .filter(leg -> {
                    AABB node = AABB.ofSize(leg.node(), 2 * half, 2 * half, 2 * half);
                    return node.contains(eye)
                            || node.clip(eye, to)
                                    .filter(hit -> hit.distanceToSqr(eye) <= wall + 0.01)
                                    .isPresent();
                })
                .min(Comparator.comparingDouble(leg -> leg.node().distanceToSqr(eye)));
    }

    /** The charge on {@code leg}'s node goes off: a blow, and it rings. */
    private void blown(ServerLevel level, Leg leg) {
        Vec3 node = leg.node();
        level.sendParticles(ParticleTypes.EXPLOSION, true, true, node.x, node.y, node.z, 6, 0.6, 0.6, 0.6, 0);
        GreatListenerSound.blast(level, node);
        GreatListenerSound.breaks(level, node);
        leg.folded = GreatListenerTuning.DEFAULT.legs().foldTicks();
        leg.over = null;
        remember(leg.foot, level.getGameTime());
        List<ServerPlayer> crew = crew(level);
        if (crew.isEmpty()) {
            return;
        }
        BossBlows.Struck struck = blows.strike(level.getServer(), crew, whole());
        if (struck.over()) {
            finish(level, crew);
            return;
        }
        for (ServerPlayer player : crew) {
            tell(
                    player,
                    Component.translatable(
                            "creature.deepcharter.great_listener_struck", struck.leftFor(level.getServer(), player)));
        }
    }

    private void finish(ServerLevel level, List<ServerPlayer> crew) {
        begin(Phase.LEAVES);
        // Not only once it is gone: a server that stops meanwhile must not find it awake.
        GreatListenerData.setAwake(level.getServer(), lair.middle(), false);
        GreatListenerSound.leaves(level, middle);
        crew.forEach(player -> player.sendSystemMessage(line("over")));
    }

    /** A shot has been heard: every node shuts. */
    void report() {
        legs.forEach(leg -> leg.shut = GreatListenerTuning.DEFAULT.legs().shutTicks());
    }

    /** Something comes down, or a pod works, at {@code at}: the nodes near it shut. */
    private void shut(Vec3 at) {
        GreatListenerTuning.Legs tuning = GreatListenerTuning.DEFAULT.legs();
        legs.stream()
                .filter(leg -> leg.foot.closerThan(at, tuning.shutBlocks()))
                .forEach(leg -> leg.shut = tuning.shutTicks());
    }

    /** What was thrown has landed at {@code at}. */
    void landed(Vec3 at) {
        if (covers(at)) {
            shut(at);
        }
    }

    /** A blast that no hand set on a node: whoever is there is told why it did nothing, where it was meant for one. */
    void blasted(ServerLevel level, Vec3 at) {
        double near = GreatListenerTuning.DEFAULT.strike().radius();
        if (phase == Phase.LISTENS && legs.stream().anyMatch(leg -> leg.node().closerThan(at, near))) {
            crew(level).forEach(player -> tell(player, line("by_hand")));
        }
    }

    /** A sonar burst: it holds still with its nodes open. True when there was something to hold. */
    boolean stun() {
        if (phase != Phase.LISTENS || down == 0) {
            return false;
        }
        stunned = GreatListenerTuning.DEFAULT.will().stunTicks();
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
                        .filter(leg -> leg.stands() && leg.fuse == 0 && (leg.shut == 0 || stunned > 0))
                        .map(Leg::node)
                        .toList()
                : List.of();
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

    /** What stands in for its body until it has one: dust where a leg stands or is to strike, light on an open node. */
    private void show(ServerLevel level) {
        for (Vec3 at : struckNext()) {
            double radius = GreatListenerTuning.DEFAULT.strike().radius() / 2;
            level.sendParticles(crystal(), at.x, at.y + 6, at.z, 12, radius, 0.5, radius, 0);
        }
        if (isDown()) {
            for (Leg leg : legs) {
                if (leg.stands()) {
                    level.sendParticles(crystal(), leg.foot.x, leg.foot.y + 1, leg.foot.z, 4, 0.2, 1, 0.2, 0);
                }
            }
        }
        for (Vec3 node : openNodes()) {
            level.sendParticles(ParticleTypes.END_ROD, node.x, node.y, node.z, 3, 0.4, 0.4, 0.4, 0);
        }
        for (Leg leg : legs) {
            if (leg.fuse > 0) {
                Vec3 node = leg.node();
                level.sendParticles(ParticleTypes.SMOKE, node.x, node.y, node.z, 6, 0.2, 0.2, 0.2, 0.02);
            }
        }
    }

    private static ParticleOptions crystal() {
        return new BlockParticleOption(ParticleTypes.BLOCK, LayerBlocks.LATTICE_CRYSTAL.defaultBlockState());
    }

    private static Component line(String name) {
        return Component.translatable("creature.deepcharter.great_listener_" + name);
    }

    /** On the action bar; in the chat for one that the Hush holds, whose line there says how to get free. */
    private static void tell(ServerPlayer player, Component line) {
        if (Hush.isHeld(player)) {
            player.sendSystemMessage(line);
            return;
        }
        // action-bar: creature.deepcharter.great_listener_warns creature.deepcharter.great_listener_lifts
        // action-bar: creature.deepcharter.great_listener_strikes_foot creature.deepcharter.great_listener_no_node
        // action-bar: creature.deepcharter.great_listener_node_taken creature.deepcharter.great_listener_node_shut
        // action-bar: creature.deepcharter.great_listener_set creature.deepcharter.great_listener_struck
        // action-bar: creature.deepcharter.great_listener_by_hand
        player.sendOverlayMessage(line);
    }
}
