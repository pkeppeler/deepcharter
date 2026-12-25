package io.github.pkeppeler.deepcharter.wreck;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.AABB;

/**
 * The wreck locator (#1676), a pod part that points to the nearest wreck in its reach: where it bears and how far up or
 * down it lies. Tier 1 finds only the wrecks of the pod's own charter, tier 2 any charter's (reaches in {@link
 * WreckTuning}). It never points to the story Prospector, PROSPECTOR-0002, which the Notes lead to.
 *
 * <p>It reads only wrecks the server already has: the loaded ones, live, and the ones {@link WreckSightings} noted
 * where they were last seen. It never loads a chunk to look. With nothing in reach it says so ({@link Reading#NONE}).
 *
 * <p>The server takes a reading every {@link WreckTuning#locatorScanTicks} ticks and syncs it with the pod, so the
 * cockpit's panel reads it on the client.
 */
public final class WreckLocator {
    public static final int VERSION = 1;
    private static final float FOUND_VOLUME = 0.5f;
    /** Above the sonar's ping (1), so the two are told apart. */
    private static final float FOUND_PITCH = 1.6f;

    private static final String[] POINTS = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};

    /**
     * What the locator shows.
     *
     * @param found whether a wreck is in reach; the offsets are 0 when not
     * @param dx blocks east from the pod's block to the wreck's
     * @param dy blocks up (negative: down)
     * @param dz blocks south (negative: north)
     * @param unpowered whether the pod has no power (stranded, out of fuel) and so took no reading: then nothing is
     *     known, which is not the same as nothing in reach
     */
    public record Reading(boolean found, int dx, int dy, int dz, boolean unpowered) {
        public static final Reading NONE = new Reading(false, 0, 0, 0);
        public static final Reading NO_POWER = new Reading(false, 0, 0, 0, true);
        public static final StreamCodec<ByteBuf, Reading> STREAM = StreamCodec.composite(
                ByteBufCodecs.BOOL,
                Reading::found,
                ByteBufCodecs.VAR_INT,
                Reading::dx,
                ByteBufCodecs.VAR_INT,
                Reading::dy,
                ByteBufCodecs.VAR_INT,
                Reading::dz,
                ByteBufCodecs.BOOL,
                Reading::unpowered,
                Reading::new);

        /** A reading the powered locator took. */
        public Reading(boolean found, int dx, int dy, int dz) {
            this(found, dx, dy, dz, false);
        }

        /** Metres across the ground to the wreck, one block to one metre (#1604). */
        public int metresAcross() {
            return (int) Math.round(Math.sqrt((double) dx * dx + (double) dz * dz));
        }

        /** Metres the wreck lies below the pod; 0 when it is level or above. */
        public int metresDown() {
            return Math.max(0, -dy);
        }

        /** Metres the wreck lies above the pod; 0 when it is level or below. */
        public int metresUp() {
            return Math.max(0, dy);
        }

        /** The compass bearing to the wreck in whole degrees, clockwise from north (-z), 0 to 359. */
        public int bearingDegrees() {
            return Math.floorMod((int) Math.round(bearing()), 360);
        }

        /** The point of the eight-point compass the wreck bears on: N, NE, E, SE, S, SW, W or NW. */
        public String compassPoint() {
            // Each point holds the 45 degrees centred on it: N from 338 to 22, NE from 23 to 67.
            return POINTS[(bearingDegrees() * 2 + 45) / 90 % POINTS.length];
        }

        /**
         * The bearing to the wreck in degrees clockwise from the way a pod at {@code yawDegrees} faces (the game's yaw:
         * 0 faces south, 90 west), from -180 to 180: 0 is dead ahead.
         */
        public double relativeDegrees(float yawDegrees) {
            double facing = yawDegrees + 180.0;
            return Math.IEEEremainder(bearing() - facing, 360.0);
        }

        private double bearing() {
            return Math.toDegrees(Math.atan2(dx, -dz));
        }
    }

    /**
     * Synced to every client that tracks the pod, not only its riders: Fabric's predicates are evaluated when tracking
     * starts and on a change, so a riders-only one would leave a player who boards later with nothing until the next
     * change (as the sonar found, mechanics.md). A reading is a few bytes once a second at most. Not saved, since the
     * next reading replaces it.
     */
    public static final AttachmentType<Versioned<Reading>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "wreck_locator"),
            builder -> builder.initializer(() -> Versioned.of(Reading.NONE))
                    .syncWith(Versioned.streamCodec(VERSION, Reading.STREAM), AttachmentSyncPredicate.all()));

    private WreckLocator() {}

    static void init() {
        PodEvents.AFTER_TICK.register(WreckLocator::afterTick);
    }

    /** The tier the pod's locator works at: 0 for none, a void part or an unreadable one. */
    public static int tier(PodEntity pod) {
        return PodComponents.effectiveTier(pod, ComponentTrack.LOCATOR);
    }

    /** The pod's locator's reach in blocks, straight-line: 0 for a pod with no locator. Works on both sides. */
    public static int reach(PodEntity pod) {
        int tier = tier(pod);
        return tier == 0 ? 0 : WreckTuning.DEFAULT.locatorRange(tier);
    }

    /** What the locator shows now, or empty for a pod with no locator. Works on both sides, from the synced state. */
    public static Optional<Reading> reading(PodEntity pod) {
        return tier(pod) == 0 ? Optional.empty() : Versioned.readable(pod, STATE);
    }

    /**
     * Server only: the nearest wreck the pod's locator finds now, or {@link Reading#NONE}. Never loads a chunk: it
     * reads the loaded wrecks and the noted places of the ones that are not loaded.
     */
    public static Reading locate(ServerLevel level, PodEntity pod) {
        int tier = tier(pod);
        if (tier == 0) {
            return Reading.NONE;
        }
        int range = WreckTuning.DEFAULT.locatorRange(tier);
        Optional<CharterId> own = PodComponents.registration(pod).map(PodComponents.Registration::owner);
        boolean ownOnly = WreckTuning.DEFAULT.locatorOwnOnly(tier);
        if (ownOnly && own.isEmpty()) {
            return Reading.NONE;
        }
        BlockPos from = pod.blockPosition();
        Nearest nearest = new Nearest(from, (long) range * range);
        // entity-query: the locator reads only loaded wrecks by design (#1676) and the noted places below cover the
        // rest; a miss reads as nothing in reach, which the panel says, and gates nothing
        List<PodEntity> loaded =
                level.getEntitiesOfClass(PodEntity.class, new AABB(from).inflate(range), Wrecks::isWreck);
        for (PodEntity wreck : loaded) {
            // A wreck on this pod's own cable is the one it is bringing home, not one to find.
            boolean onOurCable =
                    PodTowing.towerId(wreck).filter(pod.getUUID()::equals).isPresent();
            if (wreck != pod
                    && !onOurCable
                    && finds(
                            ownOnly,
                            own,
                            PodComponents.registration(wreck).map(PodComponents.Registration::owner),
                            PodComponents.isFamousProspector(wreck))) {
                nearest.consider(wreck.blockPosition());
            }
        }
        WreckSightings.readable(level.getServer()).ifPresent(sightings -> {
            for (WreckSightings.Sighting sighting : sightings.in(level.dimension())) {
                // entity-query: a loaded wreck is read live above, wherever it was towed since it was noted;
                // for one not loaded, the note is the reading, so "not loaded" means just that here
                if (level.getEntity(sighting.pod()) == null && finds(ownOnly, own, sighting.owner(), sighting.lore())) {
                    nearest.consider(sighting.pos());
                }
            }
        });
        return nearest.reading();
    }

    private static boolean finds(
            boolean ownOnly, Optional<CharterId> own, Optional<CharterId> owner, boolean storyProspector) {
        return !storyProspector && (!ownOnly || (owner.isPresent() && owner.equals(own)));
    }

    /** The nearest place considered so far within the reach. */
    private static final class Nearest {
        private final BlockPos from;
        private long best;
        private Optional<BlockPos> at = Optional.empty();

        Nearest(BlockPos from, long reachSquared) {
            this.from = from;
            this.best = reachSquared;
        }

        void consider(BlockPos pos) {
            long d = (long) from.distSqr(pos);
            if (d <= best) {
                best = d;
                at = Optional.of(pos.immutable());
            }
        }

        Reading reading() {
            return at.map(pos -> new Reading(
                            true, pos.getX() - from.getX(), pos.getY() - from.getY(), pos.getZ() - from.getZ()))
                    .orElse(Reading.NONE);
        }
    }

    private static void afterTick(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level)
                || Math.floorMod(pod.tickCount + pod.getId(), WreckTuning.DEFAULT.locatorScanTicks()) != 0) {
            return;
        }
        Optional<Reading> read = Versioned.readable(pod, STATE);
        if (read.isEmpty()) {
            return;
        }
        Reading now = PodEvents.isPowered(pod) ? locate(level, pod) : Reading.NO_POWER;
        if (!now.equals(read.get())) {
            pod.setAttached(STATE, Versioned.of(now));
            if (now.found() && !read.get().found() && !pod.getPassengers().isEmpty()) {
                // A short, high ping when a wreck first comes into reach, so a rider looking ahead hears it.
                level.playSound(
                        null,
                        pod.getX(),
                        pod.getY(),
                        pod.getZ(),
                        DeepSound.SCANNER_LOCATOR.event(),
                        SoundSource.NEUTRAL,
                        FOUND_VOLUME,
                        FOUND_PITCH);
            }
        }
    }
}
