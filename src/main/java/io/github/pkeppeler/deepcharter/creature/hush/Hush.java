package io.github.pkeppeler.deepcharter.creature.hush;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.boss.BossFights;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodGrowth;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SpacedSounds;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The Hush (#920, CREATURES.md section 6): the membrane over the Quiet, which guards the Badger grown into its shrine.
 * It hears ({@link HushEar}); woken, it lowers toward the loudest thing round the Badger, holds what it reaches and
 * crushes it slowly, and lets go when it hears nothing ({@link HushFight}).
 *
 * <p>A fight is the Badger's: whether the Hush is awake over it and how much growth still holds it are saved on it
 * ({@link PodGrowth}), and its own tick drives the fight. So a crew that dies or leaves, or a server that stops, finds
 * the same wreck, as cut as it was, and a Badger that left the Quiet has no fight. The first cut wakes the Hush, for a
 * charter that has not beaten it ({@link HushData}); the Badger leaving the Quiet ends it.
 */
public final class Hush {
    /** The fights whose Badger is loaded, by the Badger. Server thread only. */
    private static final Map<UUID, HushFight> FIGHTS = new HashMap<>();

    /** The game time of each person's last cut. */
    private static final Map<UUID, Long> LAST_CUT = new HashMap<>();

    /** The pods being set down, until they land, climb or unload. */
    private static final Set<UUID> LET_DOWN = new HashSet<>();

    /** The pitch of a blow that parts no strand: it is over before the same person's next (test_hush.py). */
    private static final float BLOW_PITCH = 1.9f;

    private static final DustParticleOptions FLECK = new DustParticleOptions(0xD9DEDC, 1.2f);
    private static final int BLOW_FLECKS = 10;
    /** Blocks a tick a pod is set down at, well under what lands hard. */
    private static final double DOWN_SPEED = 0.18;

    /** The game time at which each pilot was last told that no pod cuts the growth. */
    private static final Map<UUID, Long> LAST_TOLD = new HashMap<>();

    /** Ticks between two looks for a pilot who drills at the growth. */
    private static final int DRILL_LOOK_TICKS = 5;
    /** Ticks between two tellings of one. */
    private static final int DRILL_TELL_TICKS = 100;
    /** Blocks between a pod and the wreck within which it is the wreck it pushes at. */
    private static final double DRILL_REACH = 0.3;

    private Hush() {}

    /**
     * Sets {@code pod} down, now that nothing holds it: a pilot who took their hands off, as they were told, must not
     * pay for it with the fall. It sinks slowly until it lands or climbs.
     */
    static void letDown(PodEntity pod) {
        LET_DOWN.add(pod.getUUID());
    }

    /**
     * Whether {@code pod}, as it loads, hangs in the air of the Quiet or sinks no faster than one that is set down: as
     * it was when its pilot logged off or the server stopped, in the hold or on the way down. The world has kept
     * neither. {@link #sink} is the last thing a tick does to a pod's speed, so what is saved is never over its bound.
     */
    private static boolean hangs(PodEntity pod, ServerLevel level) {
        return !pod.onGround()
                && Math.abs(pod.getDeltaMovement().y) <= DOWN_SPEED
                && HushShape.inQuiet(level, pod.getBlockY());
    }

    private static void sink(PodEntity pod) {
        if (!LET_DOWN.contains(pod.getUUID())) {
            return;
        }
        Vec3 motion = pod.getDeltaMovement();
        if (pod.onGround() || motion.y > 0 || Wrecks.isWreck(pod)) {
            LET_DOWN.remove(pod.getUUID());
        } else if (motion.y < -DOWN_SPEED) {
            pod.setDeltaMovement(motion.x, -DOWN_SPEED, motion.z);
        }
    }

    public static void init() {
        HushSync.init();
        HushEar.init();
        BossFights.register(player -> FIGHTS.values().stream().anyMatch(fight -> fight.isWith(player)));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            FIGHTS.clear();
            LET_DOWN.clear();
            LAST_CUT.clear();
            LAST_TOLD.clear();
        });
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof PodEntity pod) {
                growIn(pod, level);
                if (hangs(pod, level)) {
                    letDown(pod);
                }
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            LET_DOWN.remove(entity.getUUID());
            HushFight fight = FIGHTS.remove(entity.getUUID());
            if (fight != null) {
                fight.vanish(level);
            }
        });
        PodEvents.AFTER_TICK.register(Hush::tick);
        PodListening.VOICES.register(level -> FIGHTS.values().stream()
                .flatMap(fight -> fight.voice(level).stream())
                .toList());
        PodCharge.BLASTED.register((level, volume, gas) -> blasted(level, volume));
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> strike(player, entity));
        OreEncumbrance.EXTRA_MASS.register(
                person -> isHeld(person) ? HushTuning.DEFAULT.hold().loadMass() : 0f);
    }

    /**
     * Grows in the wreck on its shrine: as the world sets it there, and, in a world from before this, as it loads where
     * it always lay. One that a crew has moved or registered is left alone.
     */
    private static void growIn(PodEntity pod, ServerLevel level) {
        if (pod.chassis().equals(Chassis.BADGER)
                && pod.hull() <= 0
                && !PodGrowth.isRecorded(pod)
                && !PodTowing.isTowed(pod)
                && PodComponents.registration(pod).isEmpty()
                && LayerChain.isCampaign(level)
                && BadgerShrine.isSite(level.getSeed(), pod.chunkPosition())
                && HushShape.inQuiet(level, pod.getBlockY())) {
            PodGrowth.set(pod, new PodGrowth.State(HushTuning.DEFAULT.growth().cuts(), false));
        }
    }

    private static void tick(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level)) {
            return;
        }
        for (HushFight fight : FIGHTS.values()) {
            fight.pin(pod);
        }
        sink(pod);
        PodGrowth.State growth = PodGrowth.of(pod);
        if (growth.cutsLeft() > 0 && level.getGameTime() % DRILL_LOOK_TICKS == 0) {
            tellDrillers(level, pod);
        }
        if (!growth.awake()) {
            return;
        }
        if (!HushShape.inQuiet(level, pod.getBlockY())) {
            end(pod, level);
            return;
        }
        FIGHTS.computeIfAbsent(pod.getUUID(), id -> new HushFight(pod)).tick(level, pod);
    }

    /**
     * A pilot who drives or drills into the grown-in wreck is told what cuts it, as one who strikes it from the seat
     * is. The keys are asked, not the drill, which bites on rock alone.
     */
    private static void tellDrillers(ServerLevel level, PodEntity wreck) {
        AABB near = wreck.getBoundingBox().inflate(DRILL_REACH);
        long now = level.getGameTime();
        for (ServerPlayer player : level.players()) {
            if (player.getVehicle() instanceof PodEntity pod
                    && pod.getControllingPassenger() == player
                    && !isHeld(player)
                    && (player.getLastClientInput().forward()
                            || player.getLastClientInput().sprint())
                    && pod.getBoundingBox().intersects(near)
                    && Math.abs(now - LAST_TOLD.getOrDefault(player.getUUID(), now - DRILL_TELL_TICKS))
                            >= DRILL_TELL_TICKS) {
                LAST_TOLD.put(player.getUUID(), now);
                player.sendOverlayMessage(Component.translatable("creature.deepcharter.hush_get_out"));
            }
        }
    }

    /** The Badger is out of the Quiet: every charter with someone there, and whoever tows it, is done with the Hush. */
    private static void end(PodEntity badger, ServerLevel level) {
        MinecraftServer server = level.getServer();
        PodGrowth.set(badger, PodGrowth.State.NONE);
        HushFight fight = FIGHTS.remove(badger.getUUID());
        if (fight != null) {
            fight.vanish(level);
        }
        Set<CharterId> beaten = new HashSet<>();
        Set<ServerPlayer> crew = new LinkedHashSet<>(HushFight.crowd(level, badger));
        PodTowing.tower(badger).ifPresent(tower -> {
            PodComponents.ownerCharter(tower).map(Charter::id).ifPresent(beaten::add);
            // The tower is out of the Quiet before what hangs under it.
            for (Entity rider : tower.getPassengers()) {
                if (rider instanceof ServerPlayer player) {
                    crew.add(player);
                }
            }
        });
        for (ServerPlayer player : crew) {
            Charters.readableCharterOf(server, player.getUUID())
                    .map(Charter::id)
                    .ifPresent(beaten::add);
            player.sendSystemMessage(Component.translatable("creature.deepcharter.hush_over"));
        }
        beaten.forEach(charter -> HushData.beat(server, charter));
        DeepCharter.LOGGER.info("The Badger {} left the Quiet; the Hush is done with {}", badger.getUUID(), beaten);
    }

    /** A blow on a grown-in wreck cuts at its growth, at most one each {@link HushTuning.Growth#cutTicks} a person. */
    private static InteractionResult strike(Player player, Entity entity) {
        if (!(entity instanceof PodEntity pod) || !PodGrowth.holds(pod) || player.isSpectator()) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer person) {
            if (person.isPassenger()) {
                person.sendOverlayMessage(Component.translatable("creature.deepcharter.hush_get_out"));
            } else if (HushEar.isDue(
                    LAST_CUT,
                    person.getUUID(),
                    person.level().getGameTime(),
                    HushTuning.DEFAULT.growth().cutTicks())) {
                cut(person, pod);
            }
        }
        return InteractionResult.SUCCESS;
    }

    private static void cut(ServerPlayer person, PodEntity badger) {
        HushTuning.Growth tuning = HushTuning.DEFAULT.growth();
        ServerLevel level = person.level();
        PodGrowth.State before = PodGrowth.of(badger);
        boolean wakes = !before.awake() && wakesFor(person);
        PodGrowth.State after = new PodGrowth.State(before.cutsLeft() - 1, before.awake() || wakes);
        PodGrowth.set(badger, after);
        // The cutter makes the noise, not the wreck: it is the cutter that the Hush comes down on.
        HushEar.echo(level, HushEar.top(person), HushTuning.DEFAULT.noise().cut(), tuning.cutTicks() * 2);
        int standing = tuning.standing(after.cutsLeft());
        boolean parts = standing < tuning.standing(before.cutsLeft());
        float volume = parts ? 1 : 0.4f;
        float pitch = parts ? 1 : BLOW_PITCH;
        SpacedSounds.play(
                level,
                HushEar.top(badger),
                DeepSound.CREATURE_HUSH_STRAND,
                SoundSource.HOSTILE,
                volume,
                pitch,
                HushSound.STRAND.ticksAt(pitch));
        flecks(level, person, badger);
        if (parts) {
            for (ServerPlayer player : HushFight.crowd(level, badger)) {
                if (standing > 0 && !isHeld(player)) {
                    // Not to the held, whose line says how to get free.
                    // action-bar: creature.deepcharter.hush_strand
                    player.sendOverlayMessage(Component.translatable("creature.deepcharter.hush_strand", standing));
                } else if (standing == 0) {
                    // The next step, said once, by a cut that brings the Hush down: in chat too, as a grip's line
                    // would cover it. On the bar of whoever is not held, it takes the place of the count.
                    Component free = Component.translatable("creature.deepcharter.hush_free");
                    player.sendSystemMessage(free);
                    if (!isHeld(player)) {
                        // action-bar: creature.deepcharter.hush_free
                        player.sendOverlayMessage(free);
                    }
                }
            }
        }
        if (wakes) {
            for (ServerPlayer player : HushFight.crowd(level, badger)) {
                player.sendSystemMessage(Component.translatable("creature.deepcharter.hush_wakes"));
            }
        }
    }

    /** A counted blow shakes pale flecks off the wreck on the side it landed. */
    private static void flecks(ServerLevel level, ServerPlayer person, PodEntity badger) {
        Vec3 eye = person.getEyePosition();
        AABB hull = badger.getBoundingBox();
        level.sendParticles(
                FLECK,
                Mth.clamp(eye.x, hull.minX, hull.maxX),
                Mth.clamp(eye.y - 0.3, hull.minY, hull.maxY),
                Mth.clamp(eye.z, hull.minZ, hull.maxZ),
                BLOW_FLECKS,
                0.25,
                0.25,
                0.25,
                0.02);
    }

    /** Whether the Hush wakes for {@code person}: not for the crew of a charter that is done with it. */
    private static boolean wakesFor(ServerPlayer person) {
        MinecraftServer server = person.level().getServer();
        return Charters.readableCharterOf(server, person.getUUID())
                .filter(charter -> HushData.hasBeaten(server, charter.id()))
                .isEmpty();
    }

    /** A charge has gone off: it hurts a lowered Hush it is near to, and calls one it is not. */
    private static void blasted(ServerLevel level, AABB volume) {
        if (!HushShape.inQuiet(level, (int) Math.floor(volume.getCenter().y))) {
            return;
        }
        boolean struck = false;
        for (HushFight fight : List.copyOf(FIGHTS.values())) {
            struck |= fight.struckBy(level, volume);
        }
        if (!struck) {
            HushTuning.Noise noise = HushTuning.DEFAULT.noise();
            HushEar.echo(level, volume.getCenter(), noise.blast(), noise.blastTicks());
        }
    }

    /** Whether the Hush holds {@code person} or the pod they ride. */
    public static boolean isHeld(Entity person) {
        Entity body = person.getRootVehicle();
        return FIGHTS.values().stream().anyMatch(fight -> fight.holds(body));
    }

    /** The lobe over {@code badger} while its fight is loaded. */
    // test-seam: the tests of the fight read where the skin is, as a player sees it
    public static Optional<HushShape.Lobe> lobe(PodEntity badger) {
        return Optional.ofNullable(FIGHTS.get(badger.getUUID())).map(HushFight::lobe);
    }
}
