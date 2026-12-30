package io.github.pkeppeler.deepcharter.creature.hush;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.HullCause;
import io.github.pkeppeler.deepcharter.pod.HullLosses;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SpacedSounds;
import io.github.pkeppeler.deepcharter.suit.SuitTicker;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The Hush awake over one Badger (#920): where its lobe is, what it goes to, what it holds and how much nerve it has.
 * In memory only: a fight that unloads starts again with the skin at rest.
 */
final class HushFight {
    static final ResourceKey<DamageType> CRUSHED =
            ResourceKey.create(Registries.DAMAGE_TYPE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hush"));

    /** What the fossil sensor names it by. */
    private static final Identifier KIND = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hush");

    private static final int TICKS_PER_SECOND = 20;
    /** Ticks until a line starts to fade: what it says of a charge or a decoy has them before a crush speaks again. */
    private static final int SOLID_TICKS = SuitTicker.SOLID_SECONDS * TICKS_PER_SECOND;
    /** The volume of the hold's creak at a crush: under the grip's own, and still over the drill. */
    private static final float CRUSH_VOLUME = 0.9f;
    /** Its pitch there: short enough that one crush's creak is over before the next crush. */
    private static final float CRUSH_PITCH = 1.7f;
    /** Share of the way down it comes while its tip is still off to the side of the noise. */
    private static final double STALKING = 0.55;
    /** Blocks over a head at which the person under the tip is told, and ticks before they are told again. */
    private static final double WARN_BLOCKS = 16;

    private static final int WARN_AGAIN_TICKS = 300;
    /** Blocks the tip stops over the top of what it takes: it closes over a head, it does not swallow it. */
    private static final double CLEAR = 0.15;
    /** Blocks between the tip and a top at which it has hold of it. */
    private static final double TOUCH = 0.4;
    /** Blocks it must hang down to have a body a charge can reach. */
    private static final double BODY = 5;
    /** Ticks it pulls back from a charge that does not drive it off. */
    private static final int FLINCH_TICKS = 40;
    /** What a decoy's place is asked for with, when nothing else sounds. */
    private static final Vec3 NOWHERE = new Vec3(0, Double.NEGATIVE_INFINITY, 0);

    /**
     * A grip: the ticks of its hold and where the body was taken; the game time at which it closed and said how to get
     * free; and the seconds the person's suit had left then, endless for a suit that does not run down.
     */
    private record Held(int ticks, Vec3 at, long since, float suitLeft) {}

    /** A grip that slipped, after {@code ticks} of holding, at game time {@code when}. */
    private record Slipped(int ticks, long when) {}

    private double x;
    private double z;
    private double depth;
    /** The height of the resting skin over the tip. */
    private double rest;

    private HushEar.@Nullable Noise wanted;
    private long heardAt = Long.MIN_VALUE / 2;
    /** How far down it may come over what it wants: the noise's height, or the rock over it. */
    private double goal;

    /** The decoy it goes to, if it goes to one, and the ticks it has lain on it. */
    private @Nullable Vec3 lure;

    private int smothered;

    /** Until when it listens to nothing: it has let go of someone who was silent, and they are to get away. */
    private long reprieveUntil;

    private long deafUntil;
    /**
     * The game time of the last line it said of a charge or a decoy. A crush waits for one that still stands solid and
     * came after the body's grip, whose own line has covered any before: a decoy's in the grip's tick is said first.
     */
    private long saidAt = Long.MIN_VALUE / 2;

    private double nerve;
    private long lastStruck = Long.MIN_VALUE / 2;

    private final UUID badgerId;
    private final ResourceKey<Level> level;
    /** Whether the tip has moved this tick. */
    private boolean moving;

    private Vec3 badgerAt;
    private Map<UUID, Held> held = new HashMap<>();
    /** The game time at which {@link #held} was last looked over: the Badger ticks no more once that is past. */
    private long gripped;

    private final Map<UUID, Slipped> slipped = new HashMap<>();
    private final Map<UUID, Long> warned = new HashMap<>();
    private HushShape.Lobe sent = HushShape.Lobe.NONE;

    /** What a passive listener hears of it: the tip, while it moves. */
    Optional<PodListening.Voice> voice(ServerLevel in) {
        return in.dimension().equals(level) && moving
                ? Optional.of(new PodListening.Voice(badgerId, KIND, tip()))
                : Optional.empty();
    }

    HushFight(PodEntity badger) {
        level = badger.level().dimension();
        badgerId = badger.getUUID();
        badgerAt = badger.position();
        x = badgerAt.x;
        z = badgerAt.z;
    }

    HushShape.Lobe lobe() {
        return new HushShape.Lobe(x, z, depth);
    }

    boolean holds(Entity body) {
        return held.containsKey(body.getUUID()) && body.level().dimension().equals(level) && isGripping(body.level());
    }

    /** Whether the fight is with {@code player}: they are one of its {@link #crowd}, and it goes on. */
    boolean isWith(ServerPlayer player) {
        return player.level().dimension().equals(level)
                && isGripping(player.level())
                && isUnder(player.level(), badgerAt, player);
    }

    /** Whether the Badger, whose tick is all that lets anything go, ticked in this tick or the last. */
    private boolean isGripping(Level in) {
        return in.getGameTime() - gripped <= 1;
    }

    /** Those the fight is with: everyone but spectators in the Quiet and within its hearing of {@code badger}. */
    static List<ServerPlayer> crowd(ServerLevel level, PodEntity badger) {
        return crowd(level, badger.position());
    }

    private static List<ServerPlayer> crowd(ServerLevel level, Vec3 badger) {
        return level.players().stream()
                .filter(player -> !player.isSpectator() && isUnder(level, badger, player))
                .toList();
    }

    /** Whether {@code player} is in the Quiet and near {@code badger}: a crew in the zone above is in no fight. */
    private static boolean isUnder(ServerLevel level, Vec3 badger, ServerPlayer player) {
        return HushShape.inQuiet(level, player.getBlockY()) && near(badger, player.position());
    }

    /** Whether {@code at} is within its hearing of {@code badger}, across the floor. */
    private static boolean near(Vec3 badger, Vec3 at) {
        double reach = HushTuning.DEFAULT.hearingBlocks();
        return Mth.square(at.x - badger.x) + Mth.square(at.z - badger.z) <= reach * reach;
    }

    void tick(ServerLevel level, PodEntity badger) {
        HushTuning tuning = HushTuning.DEFAULT;
        long now = level.getGameTime();
        badgerAt = badger.position();
        gripped = now;
        rest = rest(level);
        if (now % tuning.lookTicks() == 0 && now >= reprieveUntil) {
            listen(level, now);
        }
        HushShape.Lobe before = lobe();
        move(now, tuning);
        moving = !before.equals(lobe());
        smother(level, now);
        if (now >= deafUntil) {
            grip(level, now);
        }
        if (now % HushSync.EVERY_TICKS == 0 && (!lobe().equals(sent) || now % TICKS_PER_SECOND == 0)) {
            sent = lobe();
            HushSync.lobe(level, badgerId, sent);
        }
    }

    /** The fight is over or unloads: whoever watched sees the skin at rest. */
    void vanish(ServerLevel level) {
        HushSync.lobe(level, badgerId, new HushShape.Lobe(x, z, 0));
        releaseAll(level, true);
    }

    private void releaseAll(ServerLevel level, boolean tells) {
        held.keySet().forEach(id -> release(level, id, tells));
        held.clear();
    }

    /** Where the blunt end of the lobe hangs. */
    private Vec3 tip() {
        return new Vec3(x, rest - depth, z);
    }

    private double rest(ServerLevel level) {
        return LayerChain.layerAt(level, Mth.floor(badgerAt.y))
                .map(band -> HushShape.restHeight(band) + HushShape.sag(x, z))
                .orElse(badgerAt.y);
    }

    /** Picks what it goes to: the loudest noise less its distance, but a decoy before any but a charge. */
    private void listen(ServerLevel level, long now) {
        HushTuning tuning = HushTuning.DEFAULT;
        HushEar.Noise loudest = null;
        double best = 0;
        for (HushEar.Noise noise : HushEar.heard(level)) {
            double heard = noise.loud() - tuning.noise().falloff() * Math.hypot(noise.pos().x - x, noise.pos().z - z);
            if (near(badgerAt, noise.pos()) && heard > best) {
                best = heard;
                loudest = noise;
            }
        }
        Vec3 decoy = null;
        if (loudest == null || loudest.loud() < tuning.noise().blast()) {
            // It listens from the floor under its tip: a decoy's pull is meant for what walks and drifts down there.
            Vec3 sounding = DrawSources.noiseTarget(level, new Vec3(x, badgerAt.y, z), NOWHERE);
            if (sounding != NOWHERE && near(badgerAt, sounding) && HushShape.inQuiet(level, Mth.floor(sounding.y))) {
                decoy = sounding;
                loudest = new HushEar.Noise(sounding, tuning.noise().decoy());
            }
        }
        if (!Objects.equals(decoy, lure)) {
            smothered = 0;
        }
        lure = decoy;
        if (loudest != null) {
            wanted = loudest;
            heardAt = now;
            goal = floorOver(level, loudest.pos());
        } else if (now - heardAt > tuning.patienceTicks()) {
            wanted = null;
        }
    }

    /** The height it may come down to over {@code noise}: into the top of it, or onto the rock that covers it. */
    private double floorOver(ServerLevel level, Vec3 noise) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int from = Mth.floor(rest) - 1;
        for (int y = from; y > noise.y; y--) {
            if (!blocks.getBlockState(at.set(Mth.floor(noise.x), y, Mth.floor(noise.z)))
                    .getCollisionShape(blocks, at)
                    .isEmpty()) {
                return y + 1.0;
            }
        }
        return noise.y + CLEAR;
    }

    private void move(long now, HushTuning tuning) {
        HushTuning.Speed speed = tuning.speed();
        if (now < deafUntil) {
            depth = Math.max(0, depth - speed.recoil());
            return;
        }
        if (wanted == null) {
            depth = Math.max(0, depth - speed.up());
            return;
        }
        double share = speed.share(wanted.loud() / tuning.noise().decoy());
        double dx = wanted.pos().x - x;
        double dz = wanted.pos().z - z;
        double away = Math.hypot(dx, dz);
        double step = Math.min(away, speed.across() * share);
        if (away > 0) {
            x += dx / away * step;
            z += dz / away * step;
        }
        double whole = Math.max(0, rest - goal);
        double wantedDepth = away > tuning.aimBlocks() ? whole * STALKING : whole;
        depth = depth < wantedDepth
                ? Math.min(wantedDepth, depth + speed.down() * share)
                : Math.max(wantedDepth, depth - speed.up());
    }

    /** Sound dies under it: a decoy it lies on goes silent after {@link HushTuning#smotherTicks}. */
    private void smother(ServerLevel level, long now) {
        if (lure == null || now < deafUntil) {
            return;
        }
        boolean on =
                Math.hypot(lure.x - x, lure.z - z) <= HushTuning.DEFAULT.tipRadius() && rest - depth <= goal + TOUCH;
        if (on && ++smothered >= HushTuning.DEFAULT.smotherTicks()) {
            DrawSources.removeDecoy(level, lure);
            lure = null;
            smothered = 0;
            tellUnder(level, Component.translatable("creature.deepcharter.hush_smothers"));
        }
    }

    /** Puts {@code line} on the action bar of everyone under it, spectators too. */
    private void tellUnder(ServerLevel level, Component line) {
        saidAt = level.getGameTime();
        for (ServerPlayer player : level.players()) {
            if (isUnder(level, badgerAt, player)) {
                // action-bar: creature.deepcharter.hush_smothers
                // action-bar: creature.deepcharter.hush_recoils creature.deepcharter.hush_flinches
                player.sendOverlayMessage(line);
            }
        }
    }

    /** Holds and crushes what the tip is on, and warns whom it is about to reach. */
    private void grip(ServerLevel level, long now) {
        double tip = rest - depth;
        Map<UUID, Held> still = new HashMap<>();
        Set<Entity> seen = new HashSet<>();
        for (ServerPlayer player : level.players()) {
            Entity body = player.getRootVehicle();
            if (player.isSpectator()
                    || player.isCreative()
                    || !player.isAlive()
                    || !near(badgerAt, body.position())
                    || !seen.add(body)) {
                continue;
            }
            if (body instanceof PodEntity pod && Wrecks.isWreck(pod)) {
                continue;
            }
            double reach = HushTuning.DEFAULT.tipRadius() + body.getBbWidth() / 2;
            double away = Math.hypot(body.getX() - x, body.getZ() - z);
            double over = tip - body.getBoundingBox().maxY;
            if (depth > 1 && away <= reach && over <= TOUCH && rest > body.getY()) {
                still.put(body.getUUID(), grasp(level, body, now));
            } else if (depth > 1
                    && over > TOUCH
                    && over < WARN_BLOCKS
                    && away <= reach + HushTuning.DEFAULT.aimBlocks()
                    && now - warned.getOrDefault(player.getUUID(), now - WARN_AGAIN_TICKS) >= WARN_AGAIN_TICKS) {
                warned.put(player.getUUID(), now);
                warn(level, body);
            }
        }
        for (UUID id : held.keySet()) {
            if (!still.containsKey(id)) {
                slipped.put(id, new Slipped(held.get(id).ticks(), now));
                release(level, id, true);
                if (wanted == null) {
                    reprieveUntil = now + HushTuning.DEFAULT.hold().reprieveTicks();
                }
            }
        }
        held = still;
    }

    /**
     * One tick of its hold on {@code body}: the first closes on it, and a crush comes when one is due. Each crush is
     * heard and says again how to get free. A crush on the first tick has the grip's line and creak, and one that comes
     * while that creak still sounds has no creak of its own.
     */
    private Held grasp(ServerLevel level, Entity body, long now) {
        HushTuning.Hold tuning = HushTuning.DEFAULT.hold();
        Held before = held.get(body.getUUID());
        Held after = before == null
                ? new Held(ticksBefore(body.getUUID(), now), body.position(), now, suitLeft(body))
                : new Held(before.ticks() + 1, before.at(), before.since(), before.suitLeft());
        if (before == null) {
            tellHeld(body);
            SpacedSounds.play(
                    level,
                    body.position(),
                    DeepSound.CREATURE_HUSH_HOLD,
                    SoundSource.HOSTILE,
                    1,
                    1,
                    HushSound.HOLD.ticksAt(1));
        }
        int crushing = after.ticks() - tuning.graceTicks();
        if (crushing >= 0 && crushing % tuning.crushTicks() == 0) {
            if (before != null) {
                if (!isWaiting(body, after, now)) {
                    tellHeld(body);
                }
                SpacedSounds.play(
                        level,
                        body.position(),
                        DeepSound.CREATURE_HUSH_TIGHTEN,
                        SoundSource.HOSTILE,
                        CRUSH_VOLUME,
                        CRUSH_PITCH,
                        HushSound.HOLD.ticksAt(CRUSH_PITCH));
            }
            crush(level, body);
        }
        return after;
    }

    /** Whether a line that came after {@code grip} closed still stands solid on {@code body}'s action bar. */
    private boolean isWaiting(Entity body, Held grip, long now) {
        boolean said = saidAt > grip.since() && now < saidAt + SOLID_TICKS;
        return said || (body instanceof ServerPlayer person && SuitTicker.isWarningUp(person, grip.suitLeft()));
    }

    private static float suitLeft(Entity body) {
        return body instanceof ServerPlayer person ? SuitTicker.secondsLeft(person) : Float.POSITIVE_INFINITY;
    }

    /** How to get free; for a person in a breached suit, in one line with the breach, which would else cover it. */
    private static void tellHeld(Entity body) {
        if (body instanceof ServerPlayer person && SuitTicker.isBreached(person)) {
            // action-bar: creature.deepcharter.hush_holds_breached
            person.sendOverlayMessage(SuitTicker.breachedLine(true));
        } else {
            tell(body, body instanceof PodEntity ? "hush_holds_pod" : "hush_holds");
        }
    }

    private void warn(ServerLevel level, Entity body) {
        tell(body, body instanceof PodEntity ? "hush_over_pod" : "hush_over_you");
        SpacedSounds.play(
                level,
                tip(),
                DeepSound.CREATURE_HUSH_LOWER,
                SoundSource.HOSTILE,
                HushSync.OVERHEAD,
                1,
                HushSound.LOWER.ticksAt(1));
    }

    /**
     * The ticks it has held {@code id} for already as it takes hold: those of a grip that slipped a moment ago, so that
     * a step out of its reach and back buys no new grace.
     */
    private int ticksBefore(UUID id, long now) {
        slipped.values()
                .removeIf(slip -> now - slip.when() > HushTuning.DEFAULT.hold().regripTicks());
        Slipped slip = slipped.get(id);
        return slip == null ? 0 : slip.ticks() + 1;
    }

    /** What it held is free: a pod is set down, and, unless something else is being said, everyone in it is told. */
    private static void release(ServerLevel level, UUID id, boolean tells) {
        // entity-query: by the id of a body that was held in this level a tick ago; one that has left it needs no word
        Entity body = level.getEntity(id);
        if (body == null || !body.isAlive()) {
            return;
        }
        if (body instanceof PodEntity pod) {
            Hush.letDown(pod);
        }
        if (tells) {
            tell(body, body instanceof PodEntity ? "hush_lets_go_pod" : "hush_lets_go");
            SpacedSounds.play(
                    level,
                    body.position(),
                    DeepSound.CREATURE_HUSH_LET_GO,
                    SoundSource.HOSTILE,
                    1,
                    1,
                    HushSound.LET_GO.ticksAt(1));
        }
    }

    private static void crush(ServerLevel level, Entity body) {
        HushTuning.Hold tuning = HushTuning.DEFAULT.hold();
        if (body instanceof PodEntity pod) {
            HullLosses.take(pod, HullCause.HUSH, pod.maxHull() * tuning.hullShare());
        } else if (body instanceof ServerPlayer person) {
            DamageSource crushed = new DamageSource(
                    level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(CRUSHED));
            person.hurtServer(level, crushed, tuning.personDamage());
        }
    }

    /**
     * Keeps a pod it holds where it was taken. The pod's own tick has moved it. One that has left the level, or whose
     * Badger ticks no more, is let go.
     */
    void pin(PodEntity pod) {
        Held grip = held.get(pod.getUUID());
        if (grip == null) {
            return;
        }
        if (!holds(pod)) {
            held.remove(pod.getUUID());
            if (pod.level() instanceof ServerLevel in && in.dimension().equals(level)) {
                release(in, pod.getUUID(), true);
            }
        } else if (!Wrecks.isWreck(pod)) {
            pod.setDeltaMovement(Vec3.ZERO);
            pod.setPos(grip.at());
        }
    }

    /** Whether a blast of {@code volume} is near the lowered body, which it then hurts. */
    boolean struckBy(ServerLevel level, AABB volume) {
        long now = level.getGameTime();
        HushTuning.Nerve tuning = HushTuning.DEFAULT.nerve();
        if (depth < BODY || now < deafUntil || !near(badgerAt, volume.getCenter())) {
            return false;
        }
        AABB body = new AABB(x, rest - depth, z, x, rest, z)
                .inflate(HushTuning.DEFAULT.tipRadius(), 0, HushTuning.DEFAULT.tipRadius());
        if (PodCharge.reachShare(volume, body, tuning.reachBlocks()) <= 0) {
            return false;
        }
        if (now - lastStruck > tuning.steadyTicks()) {
            nerve = wholeNerve(level);
        }
        lastStruck = now;
        nerve -= 1;
        boolean driven = nerve <= 0;
        deafUntil = now + (driven ? tuning.recoilTicks() : FLINCH_TICKS);
        if (driven) {
            lastStruck = Long.MIN_VALUE / 2;
        }
        wanted = null;
        releaseAll(level, false);
        float loud = driven ? HushSync.OVERHEAD : HushSync.FLINCH;
        float pitch = driven ? 1 : 1.4f;
        SpacedSounds.play(
                level,
                tip(),
                DeepSound.CREATURE_HUSH_RECOIL,
                SoundSource.HOSTILE,
                loud,
                pitch,
                HushSound.RECOIL.ticksAt(pitch));
        Component line = driven
                ? Component.translatable("creature.deepcharter.hush_recoils", tuning.recoilTicks() / TICKS_PER_SECOND)
                : Component.translatable("creature.deepcharter.hush_flinches", Mth.ceil(nerve));
        tellUnder(level, line);
        return true;
    }

    /** The charges that drive it off from all that is under it now: each pod once, and each person on foot. */
    private double wholeNerve(ServerLevel level) {
        List<Entity> bodies = crowd(level, badgerAt).stream()
                .map(Entity::getRootVehicle)
                .distinct()
                .toList();
        int pods = (int) bodies.stream().filter(PodEntity.class::isInstance).count();
        return HushTuning.DEFAULT.nerve().whole(pods, bodies.size() - pods);
    }

    private static void tell(Entity body, String key) {
        Component line = Component.translatable("creature.deepcharter." + key);
        if (body instanceof ServerPlayer person) {
            // action-bar: creature.deepcharter.hush_holds creature.deepcharter.hush_over_you
            // action-bar: creature.deepcharter.hush_lets_go
            person.sendOverlayMessage(line);
        }
        for (Entity rider : body.getPassengers()) {
            if (rider instanceof ServerPlayer crew) {
                // action-bar: creature.deepcharter.hush_holds_pod creature.deepcharter.hush_over_pod
                // action-bar: creature.deepcharter.hush_lets_go_pod
                crew.sendOverlayMessage(line);
            }
        }
    }
}
