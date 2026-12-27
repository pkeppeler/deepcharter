package io.github.pkeppeler.deepcharter.wreck;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.LayerStructures;
import io.github.pkeppeler.deepcharter.layer.StructureSite;
import io.github.pkeppeler.deepcharter.layer.UnvisitedWrecks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.Serials;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/**
 * The way to another Prospector for a crew that needs one and knows that PROSPECTOR-0002 is gone from her bay (#2648,
 * ADR 0299). A crew knows once a member has stood in the empty bay, or when it had a Prospector itself and 0002 has
 * been restored. The way is to the nearest wreck site that still has its wreck: one nobody has been to ({@link
 * UnvisitedWrecks}), or one whose Prospector the server has on record there ({@link WreckSightings}).
 *
 * <p>It never loads a chunk to look, and it says a direction and a rough distance, never a place.
 */
public final class ProspectorTrail {
    /** The distance is told in steps of this many blocks, so that the way there is not a wreck locator's needle. */
    private static final int STEP = 50;

    /** Blocks beyond the bay's own bounds that still count as standing in front of it. */
    private static final int BAY_MARGIN = 4;

    /** Blocks from a site's middle within which its wreck still lies at the site: the length of the scar and a bit. */
    private static final int AT_SITE = 24;

    /** Blocks from the wreck they found within which a crew is at it, and needs no way there. */
    private static final int BESIDE = 48;

    /** Rings of spacing cells round the player that are searched. */
    private static final int MOST_RINGS = 4;

    /**
     * What a crew is told.
     *
     * @param way where the next one lies; empty when none is known for a long way round
     */
    public record Hint(Optional<Way> way) {}

    /** Whether the hollow a wreck lies in is over a player's pod, under it, or open to it. */
    public enum Height {
        ABOVE,
        BELOW,
        LEVEL
    }

    /**
     * The way to go.
     *
     * @param point  the point of the compass, as {@link WreckLocator.Reading#compassPoint} names it
     * @param eighth that point's place on the compass, 0 for north and then clockwise
     * @param metres the rough distance across the ground; 0 when it is close by
     * @param height whether it is over or under the player
     * @param zone   the biome of the zone it lies in; empty above ground
     */
    public record Way(String point, int eighth, int metres, Height height, Optional<Identifier> zone) {}

    /** Where a wreck lies, and the blocks of hollow over its floor there. */
    public record Place(ResourceKey<Level> level, BlockPos pos, int hollow) {}

    /**
     * What a search found.
     *
     * @param best    the nearest site with a wreck, as far as is known
     * @param reading whether a site that could be nearer is being read, so that a later search may say otherwise
     */
    public record Search(Optional<Place> best, boolean reading) {}

    /** Where each player was last sent, kept while a site near them is being read. Not saved. */
    private static final Map<UUID, Place> LAST = new HashMap<>();

    private ProspectorTrail() {}

    static void init() {
        PodEvents.REGISTERED.register((pod, owner) -> {
            if (isBigger(pod) && pod.level() instanceof ServerLevel level) {
                own(level.getServer(), owner, pod);
            }
        });
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            // One given up is destroyed as it loads, and is its crew's no more.
            if (entity instanceof PodEntity pod
                    && isBigger(pod)
                    && !pod.isRemoved()
                    && !PodEvents.WRITTEN_OFF.invoker().isWrittenOff(pod)) {
                PodComponents.registration(pod).ifPresent(owned -> own(level.getServer(), owned.owner(), pod));
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> LAST.remove(handler.getPlayer().getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> LAST.clear());
    }

    /** A Prospector or a pod that takes a crew deeper, after which it needs none. */
    private static boolean isBigger(PodEntity pod) {
        return !pod.chassis().isTug() && pod.chassis().tierCap() > Chassis.MOLE.tierCap();
    }

    private static void own(MinecraftServer server, CharterId owner, PodEntity pod) {
        ProspectorTrailData.readable(server).ifPresent(data -> data.own(owner, pod.getUUID()));
    }

    /** {@code owner} has taken {@code pod} over from a charter that is gone. */
    public static void takenOver(MinecraftServer server, CharterId owner, PodEntity pod) {
        if (isBigger(pod)) {
            own(server, owner, pod);
        }
    }

    /** {@code pod} was scrapped, or given up for a bare one: it is no longer its crew's. */
    public static void ended(MinecraftServer server, UUID pod) {
        ProspectorTrailData.readable(server).ifPresent(data -> data.disown(pod));
    }

    /**
     * Notes what {@code player} sees for their charter: the bay with nothing in it, and a wreck within {@code reach}
     * blocks. Never throws.
     *
     * @param towedHome whether the charter has towed a Prospector home, so that one lying there can be its own
     */
    public static void look(ServerPlayer player, int reach, boolean towedHome) {
        ServerLevel level = player.level();
        MinecraftServer server = level.getServer();
        Optional<CharterId> charter =
                Charters.readableCharterOf(server, player.getUUID()).map(found -> found.id());
        Optional<ProspectorTrailData> data = ProspectorTrailData.readable(server);
        if (charter.isEmpty() || data.isEmpty() || player.isSpectator()) {
            return;
        }
        if (!data.get().of(charter.get()).told() && isInBay(player) && isBayEmpty(level)) {
            data.get().tell(charter.get());
        }
        // entity-query: a few blocks round the player, whose chunks are entity-ticking; a miss waits for the next look
        level
                .getEntitiesOfClass(
                        PodEntity.class,
                        player.getBoundingBox().inflate(reach),
                        pod -> isFind(pod) && mayBeOurs(server, charter.get(), pod, towedHome))
                .stream()
                .findFirst()
                .ifPresent(pod -> data.get().find(charter.get(), pod.getUUID()));
        noteItsCable(level, data.get(), charter.get());
    }

    /** Notes whose cable the wreck that {@code charter} found is on, if it is on one here. */
    private static void noteItsCable(ServerLevel level, ProspectorTrailData data, CharterId charter) {
        data.of(charter)
                .found()
                // entity-query: one that is not loaded is noted at a later look, or was at an earlier one
                .flatMap(id -> level.getEntity(id) instanceof PodEntity pod ? PodTowing.tower(pod) : Optional.empty())
                .flatMap(PodComponents::registration)
                .ifPresent(tower -> data.haul(charter, tower.owner().equals(charter)));
    }

    /**
     * The way for {@code player}, or empty when their crew needs none, does not know that it does, or no site is known
     * yet. Never throws and loads nothing.
     *
     * @param hadOne    whether the charter has restored a Prospector
     * @param towedHome as for {@link #look}
     * @param alone     whether the player needs one whatever the rest of the crew has
     */
    public static Optional<Hint> of(ServerPlayer player, boolean hadOne, boolean towedHome, boolean alone) {
        ServerLevel level = player.level();
        MinecraftServer server = level.getServer();
        Optional<CharterId> charter =
                Charters.readableCharterOf(server, player.getUUID()).map(found -> found.id());
        Optional<ProspectorTrailData> data = ProspectorTrailData.readable(server);
        if (charter.isEmpty() || data.isEmpty()) {
            return Optional.empty();
        }
        ProspectorTrailData.Crew crew = data.get().of(charter.get());
        boolean owns = crew.pods().map(pods -> !pods.isEmpty()).orElse(hadOne);
        if ((owns && !alone) || !(crew.told() || (hadOne && isStoryRestored(server))) || isStoryInHerBay(level)) {
            return Optional.empty();
        }
        BlockPos from = player.blockPosition();
        if (crew.found().isPresent()) {
            UUID id = crew.found().get();
            Optional<GlobalPos> lies = lies(server, charter.get(), id, towedHome);
            boolean atHome = lies.filter(
                            at -> WreckEvents.AT_HOME.invoker().isAtHome(server, id, at.dimension(), at.pos()))
                    .isPresent();
            // One they left on the way themselves is theirs to go back to: the steps say what to do with it.
            if (lies.isPresent() && (atHome || crew.hauled() || isTowed(level, id))) {
                return Optional.empty();
            }
            // On a cable, and with its ground not loaded nobody can say whose.
            Optional<GlobalPos> here =
                    lies.filter(at -> at.dimension() == level.dimension() && !PodTowing.isOnCable(server, id));
            if (here.isPresent()) {
                BlockPos at = here.get().pos();
                return at.closerThan(from, BESIDE)
                        ? Optional.empty()
                        : Optional.of(new Hint(Optional.of(
                                way(level, from, new Place(level.dimension(), at, Chassis.PROSPECTOR.boreHeight())))));
            }
        }
        Search search = search(level, from);
        Optional<Place> last =
                Optional.ofNullable(LAST.get(player.getUUID())).filter(at -> at.level() == level.dimension());
        if (search.reading()) {
            // What it said stands until the sites are read, so that no line comes and goes under the reader.
            return last.map(at -> new Hint(Optional.of(way(level, from, at))));
        }
        search.best().ifPresent(at -> LAST.put(player.getUUID(), at));
        return Optional.of(new Hint(search.best().map(at -> way(level, from, at))));
    }

    /** The rough way from {@code from}, the block a player's feet are in, to {@code place}. */
    // test-seam: the test checks the steps at their edges
    public static Way way(ServerLevel level, BlockPos from, Place place) {
        BlockPos to = place.pos();
        int dx = to.getX() - from.getX();
        int dz = to.getZ() - from.getZ();
        int metres = (int) (Math.round(Math.hypot(dx, dz) / STEP) * STEP);
        Height height = to.getY() >= from.getY() + Chassis.MOLE.boreHeight()
                ? Height.ABOVE
                : to.getY() + place.hollow() <= from.getY() ? Height.BELOW : Height.LEVEL;
        return new Way(
                WreckLocator.Reading.compassPoint(dx, dz),
                WreckLocator.Reading.compassEighth(dx, dz),
                metres,
                height,
                Zones.of(level, to.getY()).map(Zones.Zone::id));
    }

    /** The site nearest {@code from} across the ground that still has its wreck. */
    // test-seam: the test needs the place, which the line keeps to itself
    public static Search search(ServerLevel level, BlockPos from) {
        List<BlockPos> known = known(level);
        for (int rings = 1; ; rings++) {
            List<UnvisitedWrecks.Site> sites = UnvisitedWrecks.sitesRound(level, from, rings);
            Optional<UnvisitedWrecks.Site> best = sites.stream()
                    .filter(site -> hasItsWreck(site, known))
                    .min(Comparator.comparingDouble(site -> across(from, site.origin())));
            double nearest = best.map(site -> across(from, site.origin())).orElse(Double.MAX_VALUE);
            boolean reading = sites.stream().anyMatch(site -> site.reading() && across(from, site.origin()) < nearest);
            // A farther ring can hold no nearer one than its own inner edge, and is not read before this one is.
            if (reading || nearest <= UnvisitedWrecks.clearOf(rings) || rings == MOST_RINGS) {
                return new Search(
                        best.map(site -> new Place(level.dimension(), site.origin(), site.height())), reading);
            }
        }
    }

    /** Whether a Prospector lies at {@code site}, or will once somebody comes; no while that is being read. */
    private static boolean hasItsWreck(UnvisitedWrecks.Site site, List<BlockPos> known) {
        return site.finished()
                .filter(finished ->
                        !finished || known.stream().anyMatch(wreck -> wreck.closerThan(site.origin(), AT_SITE)))
                .isPresent();
    }

    private static double across(BlockPos from, BlockPos to) {
        return Math.hypot(to.getX() - from.getX(), to.getZ() - from.getZ());
    }

    /** Where in {@code level} the server knows of a Prospector that anybody may take, 0002 left to the Notes. */
    private static List<BlockPos> known(ServerLevel level) {
        return WreckSightings.readable(level.getServer()).stream()
                .flatMap(sightings -> sightings.in(level.dimension()).stream())
                .filter(seen -> isProspector(seen) && !seen.lore() && !seen.unclaimable())
                .filter(seen -> !isTowed(level, seen.pod()))
                .flatMap(seen -> LastingWreck.lies(level, seen.pod()).stream())
                .filter(at -> at.dimension() == level.dimension())
                .map(GlobalPos::pos)
                .toList();
    }

    /** One noted before the chassis was is taken for one: only a Prospector lies at a wreck site. */
    private static boolean isProspector(WreckSightings.Sighting seen) {
        return seen.chassis().filter(id -> !id.equals(Chassis.PROSPECTOR.id())).isEmpty();
    }

    private static boolean isTowed(ServerLevel level, UUID id) {
        // entity-query: one that is not loaded is on nobody's cable that can bring it in
        return level.getEntity(id) instanceof PodEntity pod && PodTowing.isTowed(pod);
    }

    /** Where the wreck a crew found lies, while it is still there for it: on no other's cable and in no other's bay. */
    private static Optional<GlobalPos> lies(MinecraftServer server, CharterId charter, UUID id, boolean towedHome) {
        return WreckSightings.find(server, id)
                .flatMap(seen -> Optional.ofNullable(server.getLevel(seen.level())))
                .flatMap(level -> {
                    // entity-query: one that is not loaded is read from its sighting
                    if (level.getEntity(id) instanceof PodEntity pod && !mayBeOurs(server, charter, pod, towedHome)) {
                        return Optional.empty();
                    }
                    return LastingWreck.lies(level, id);
                })
                .filter(at ->
                        towedHome || !WreckEvents.AT_HOME.invoker().isAtHome(server, id, at.dimension(), at.pos()));
    }

    private static boolean mayBeOurs(MinecraftServer server, CharterId charter, PodEntity wreck, boolean towedHome) {
        return !WreckLocator.onAnotherCrewsCable(server, Optional.of(charter), wreck)
                && (towedHome
                        || !WreckEvents.AT_HOME
                                .invoker()
                                .isAtHome(server, wreck.getUUID(), wreck.level().dimension(), wreck.blockPosition()));
    }

    /** A Prospector's wreck that nobody owns. */
    private static boolean isFind(PodEntity pod) {
        return pod.chassis().equals(Chassis.PROSPECTOR)
                && Wrecks.isWreck(pod)
                && PodComponents.registration(pod).isEmpty();
    }

    /** Whether {@code player} stands in PROSPECTOR-0002's bay, empty or not. */
    public static boolean isInBay(ServerPlayer player) {
        return LayerStructures.prospector(player.level())
                .filter(site -> site.bounds().inflatedBy(BAY_MARGIN).isInside(player.blockPosition()))
                .isPresent();
    }

    /** Whether PROSPECTOR-0002's bay holds no Prospector to take. False while its ground does not tick. */
    private static boolean isBayEmpty(ServerLevel level) {
        return LayerStructures.prospector(level)
                .map(StructureSite::origin)
                // A pod made as its chunk loads is hidden from a query until the chunk ticks (#1151).
                .filter(at ->
                        level.areEntitiesLoaded(ChunkPos.containing(at).pack()) && level.isPositionEntityTicking(at))
                // entity-query: the bay's own chunk was checked above
                .filter(at -> level.getEntitiesOfClass(
                                PodEntity.class, new AABB(at).inflate(AT_SITE), ProspectorTrail::isFind)
                        .isEmpty())
                .isPresent();
    }

    /** Whether PROSPECTOR-0002 lies in her bay, or was brought back to it, as far as the server knows. */
    private static boolean isStoryInHerBay(ServerLevel level) {
        Optional<BlockPos> bay = LayerStructures.prospector(level).map(StructureSite::origin);
        return bay.isPresent()
                && WreckSightings.readable(level.getServer()).stream()
                        .flatMap(sightings -> sightings.in(level.dimension()).stream())
                        .filter(WreckSightings.Sighting::lore)
                        .flatMap(seen -> LastingWreck.lies(level, seen.pod()).stream())
                        .anyMatch(at ->
                                at.dimension() == level.dimension() && at.pos().closerThan(bay.get(), AT_SITE));
    }

    private static boolean isStoryRestored(MinecraftServer server) {
        Serials serials = Serials.get(server);
        return serials.isReadable() && serials.isHeld(Serials.FAMOUS_PROSPECTOR);
    }
}
