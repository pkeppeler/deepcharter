package io.github.pkeppeler.deepcharter.wreck;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.handbook.placed.HalsMole;
import io.github.pkeppeler.deepcharter.layer.UnvisitedWrecks;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.AABB;

/**
 * The wreck locator (#1676), a pod part that points to the nearest wreck in its reach: where it bears and how far up or
 * down it lies. Tier 1 finds the wrecks of the pod's own charter and nobody's, tier 2 any, and says what is in its hold
 * (reaches in {@link WreckTuning}). It never points to the story Prospector, PROSPECTOR-0002, which the Notes lead to,
 * nor to the wreck on the pod's own cable, nor to an unowned one on another crew's cable, nor to one that is at home
 * ({@link WreckEvents#AT_HOME}).
 *
 * <p>It never loads a chunk to look. It reads the loaded wrecks live, the ones {@link WreckSightings} noted where they
 * were last seen, the Prospectors' sites in ground nobody has visited, which the world's seed places
 * ({@link UnvisitedWrecks}), and the shrine, the head of Convoy Nine and Checkpoint while one is due there to the pod's
 * charter ({@link ShrineWreck}, {@link ConvoyWreck}, {@link CrawlerWreck}), and MOLE-0117 while that charter looks for
 * it ({@link HalsMole}). A reading of nothing ({@link Reading#NONE}) claims only that no signal is in reach.
 *
 * <p>The server takes a reading every {@link WreckTuning#locatorScanTicks} ticks and syncs it with the pod, so the
 * cockpit's panel reads it on the client.
 */
public final class WreckLocator {
    public static final int VERSION = 3;
    private static final float FOUND_VOLUME = 0.5f;
    /** Above the sonar's ping (1), so the two are told apart. */
    private static final float FOUND_PITCH = 1.6f;

    private static final String[] POINTS = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};

    /** Whose wreck it is, to the pod that reads it. A charter that is gone or dormant owns nothing. */
    public enum Whose {
        OWN,
        NOBODY,
        OTHER,
        /** MOLE-0117 (#2760), which goes by its name: it is nobody's to take, and says so nowhere. */
        MOLE_0117;

        static final StreamCodec<ByteBuf, Whose> STREAM =
                ByteBufCodecs.idMapper(index -> values()[index], Whose::ordinal);
    }

    /**
     * What the locator shows.
     *
     * @param found whether a wreck is in reach; the offsets are 0 when not
     * @param dx blocks east from the pod's block to the wreck's
     * @param dy blocks up (negative: down)
     * @param dz blocks south (negative: north)
     * @param unpowered whether the pod has no power (stranded, out of fuel) and so took no reading: then nothing is
     *     known, which is not the same as nothing in reach
     * @param whose whose wreck it is; {@link Whose#NOBODY} when none is found
     * @param hold what is in it, for a locator that reads holds and a wreck found
     * @param chassis the id of the chassis the wreck is on, when known
     */
    public record Reading(
            boolean found,
            int dx,
            int dy,
            int dz,
            boolean unpowered,
            Whose whose,
            Optional<WreckHold> hold,
            Optional<String> chassis) {
        public static final Reading NONE =
                new Reading(false, 0, 0, 0, false, Whose.NOBODY, Optional.empty(), Optional.empty());
        public static final Reading NO_POWER =
                new Reading(false, 0, 0, 0, true, Whose.NOBODY, Optional.empty(), Optional.empty());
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
                Whose.STREAM,
                Reading::whose,
                ByteBufCodecs.optional(WreckHold.STREAM),
                Reading::hold,
                ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8),
                Reading::chassis,
                Reading::new);

        /** The way from {@code from} to {@code to}, with nothing said of what lies there. */
        static Reading towards(BlockPos from, BlockPos to) {
            return new Reading(
                    true,
                    to.getX() - from.getX(),
                    to.getY() - from.getY(),
                    to.getZ() - from.getZ(),
                    false,
                    Whose.NOBODY,
                    Optional.empty(),
                    Optional.empty());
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

        /** The compass bearing in whole degrees, clockwise from north (-z), 0 to 359. */
        private static int bearingDegrees(int dx, int dz) {
            return Math.floorMod((int) Math.round(bearing(dx, dz)), 360);
        }

        /**
         * The point of the eight-point compass that lies {@code dx} blocks east and {@code dz} south: N, NE, E, SE, S,
         * SW, W or NW.
         */
        public static String compassPoint(int dx, int dz) {
            return POINTS[compassEighth(dx, dz)];
        }

        /** {@link #compassPoint}'s place on the compass: 0 for N, then clockwise to 7 for NW. */
        static int compassEighth(int dx, int dz) {
            // Each point holds the 45 degrees centred on it: N from 338 to 22, NE from 23 to 67.
            return (bearingDegrees(dx, dz) * 2 + 45) / 90 % POINTS.length;
        }

        /**
         * The bearing to the wreck in degrees clockwise from the way a pod at {@code yawDegrees} faces (the game's yaw:
         * 0 faces south, 90 west), from -180 to 180: 0 is dead ahead.
         */
        public double relativeDegrees(float yawDegrees) {
            double facing = yawDegrees + 180.0;
            return Math.IEEEremainder(bearing(dx, dz) - facing, 360.0);
        }

        private static double bearing(int dx, int dz) {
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
     * reads the loaded wrecks, the noted places of the ones that are not loaded, and the sites not yet visited.
     */
    public static Reading locate(ServerLevel level, PodEntity pod) {
        int tier = tier(pod);
        if (tier == 0) {
            return Reading.NONE;
        }
        int range = WreckTuning.DEFAULT.locatorRange(tier);
        boolean any = WreckTuning.DEFAULT.locatorFindsAny(tier);
        MinecraftServer server = level.getServer();
        Optional<CharterId> own = PodComponents.registration(pod).map(PodComponents.Registration::owner);
        BlockPos from = pod.blockPosition();
        Nearest nearest = new Nearest(from, (long) range * range, any);
        // entity-query: the locator reads only loaded wrecks by design (#1676) and the noted places below cover the
        // rest; a miss reads as no signal, and gates nothing
        List<PodEntity> loaded =
                level.getEntitiesOfClass(PodEntity.class, new AABB(from).inflate(range), Wrecks::isWreck);
        for (PodEntity wreck : loaded) {
            // A wreck on this pod's own cable is the one it is bringing home, not one to find.
            boolean onOurCable =
                    PodTowing.towerId(wreck).filter(pod.getUUID()::equals).isPresent();
            // One given up may lie there until its pilot is back for their pack, and is not there to find.
            if (wreck != pod
                    && !onOurCable
                    && !PodComponents.isFamousProspector(wreck)
                    && !PodEvents.WRITTEN_OFF.invoker().isWrittenOff(wreck)
                    && !WreckEvents.AT_HOME
                            .invoker()
                            .isAtHome(server, wreck.getUUID(), level.dimension(), wreck.blockPosition())) {
                Whose whose = whose(
                        server,
                        own,
                        PodComponents.registration(wreck).map(PodComponents.Registration::owner),
                        WreckSightings.Sighting.unclaimable(wreck));
                if (whose != Whose.NOBODY || !onAnotherCrewsCable(server, own, wreck)) {
                    nearest.consider(
                            wreck.blockPosition(),
                            whose,
                            Optional.of(wreck.chassis().id()),
                            () -> WreckHold.of(wreck));
                }
            }
        }
        WreckSightings.readable(server).ifPresent(sightings -> {
            for (WreckSightings.Sighting sighting : sightings.in(level.dimension())) {
                // entity-query: a loaded wreck is read live above, wherever it was towed since it was noted;
                // for one not loaded, the note is the reading, so "not loaded" means just that here
                if (level.getEntity(sighting.pod()) == null
                        && !sighting.lore()
                        && !WreckEvents.AT_HOME
                                .invoker()
                                .isAtHome(server, sighting.pod(), sighting.level(), sighting.pos())) {
                    Whose whose = whose(server, own, sighting.owner(), sighting.unclaimable());
                    nearest.consider(sighting.pos(), whose, sighting.chassis(), sighting::hold);
                }
            }
        });
        UnvisitedWrecks.prospectors(level, from, range).forEach(at -> nearest.considerUnseen(at, Chassis.PROSPECTOR));
        ConvoyWreck.awaited(level, own, from, range).ifPresent(at -> nearest.considerUnseen(at, Chassis.HAULER));
        ShrineWreck.awaited(level, own, from, range).ifPresent(at -> nearest.considerUnseen(at, Chassis.BADGER));
        CrawlerWreck.awaited(level, own, from, range).ifPresent(at -> nearest.considerUnseen(at, Chassis.CRAWLER));
        own.flatMap(charter -> HalsMole.soughtBy(level, charter)).ifPresent(nearest::considerHalsMole);
        return nearest.reading();
    }

    /**
     * Whether a pod of another crew has {@code wreck} on its cable: that crew is bringing it in. A tower that is itself
     * a wreck brings nothing in, and may keep the cable for good. Of a wreck that is not loaded
     * it is not asked: the pod that tows one brings it in only while both are loaded.
     */
    static boolean onAnotherCrewsCable(MinecraftServer server, Optional<CharterId> own, PodEntity wreck) {
        return PodTowing.tower(wreck)
                .filter(tower -> !Wrecks.isWreck(tower)
                        && whose(
                                        server,
                                        own,
                                        PodComponents.registration(tower).map(PodComponents.Registration::owner),
                                        false)
                                == Whose.OTHER)
                .isPresent();
    }

    /** A wreck whose saved parts cannot be read is not anyone's to take, so it is {@link Whose#OTHER}. */
    private static Whose whose(
            MinecraftServer server, Optional<CharterId> own, Optional<CharterId> owner, boolean unclaimable) {
        if (unclaimable) {
            return Whose.OTHER;
        }
        Optional<CharterId> live = owner.filter(id -> Charters.readableFind(server, id)
                .filter(charter -> !charter.dormant())
                .isPresent());
        if (live.isEmpty()) {
            return Whose.NOBODY;
        }
        return live.equals(own) ? Whose.OWN : Whose.OTHER;
    }

    /**
     * The nearest wreck considered so far within the reach that the tier finds. Of wrecks equally far, the one at the
     * lowest block position ({@link BlockPos#compareTo}: y, then z, then x) wins, whatever order they come in, so the
     * needle does not jump between them.
     */
    private static final class Nearest {
        private final BlockPos from;
        private final boolean any;
        private long best;
        private Optional<BlockPos> at = Optional.empty();
        private Reading reading = Reading.NONE;

        Nearest(BlockPos from, long reachSquared, boolean any) {
            this.from = from;
            this.best = reachSquared;
            this.any = any;
        }

        /** {@code hold} is asked only for a wreck that becomes the nearest of a tier that reads holds. */
        void consider(BlockPos pos, Whose whose, Optional<String> chassis, Supplier<WreckHold> hold) {
            take(pos, whose, chassis, () -> any ? Optional.of(hold.get()) : Optional.empty());
        }

        /** MOLE-0117 is there for every tier, and of its hold there is nothing to say. */
        void considerHalsMole(BlockPos pos) {
            take(pos, Whose.MOLE_0117, Optional.empty(), Optional::empty);
        }

        private void take(BlockPos pos, Whose whose, Optional<String> chassis, Supplier<Optional<WreckHold>> hold) {
            long d = (long) from.distSqr(pos);
            boolean tieWon =
                    d == best && at.map(held -> pos.compareTo(held) < 0).orElse(true);
            boolean nearer = d < best || tieWon;
            if (nearer && (any || whose != Whose.OTHER)) {
                best = d;
                at = Optional.of(pos.immutable());
                reading = new Reading(
                        true,
                        pos.getX() - from.getX(),
                        pos.getY() - from.getY(),
                        pos.getZ() - from.getZ(),
                        false,
                        whose,
                        hold.get(),
                        chassis);
            }
        }

        /** Considers a wreck that nobody has seen: it will lie at {@code pos}, nobody's, once somebody comes near. */
        void considerUnseen(BlockPos pos, Chassis chassis) {
            consider(pos, Whose.NOBODY, Optional.of(chassis.id()), () -> WreckHold.UNKNOWN);
        }

        Reading reading() {
            return reading;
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
