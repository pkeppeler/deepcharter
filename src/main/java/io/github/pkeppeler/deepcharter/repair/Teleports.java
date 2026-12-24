package io.github.pkeppeler.deepcharter.repair;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodCargo;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The emergency teleporters (SPEC section 11): the pod and everyone in it go to the colony, and the whole hold is left
 * behind as item entities where the pod was. Nothing mined teleports.
 */
public final class Teleports {
    /** How many random spots a scattering teleporter tries before it falls back to the exact column. */
    private static final int SCATTER_TRIES = 5;

    /** Chunks out from the landing chunk that its arrival ticket loads: 2 makes the landing chunk tick entities. */
    private static final int ARRIVAL_RADIUS = 2;

    /**
     * The most wall-clock time a teleport spends running the landing level's queued chunk tasks before the pod moves:
     * 2 ms at most was measured (#1364), so 20 ms leaves room on a loaded server and still under half a tick. Past it
     * the pod moves anyway, and its rider's client loses it for a tick, as before #1364.
     */
    private static final long SETTLE_BUDGET_NANOS = 20_000_000L;

    private Teleports() {}

    /**
     * Where the teleporters take a pod: the colony's respawn point, or the world spawn while the colony is not built or its
     * data is unreadable.
     */
    private static GlobalPos destination(MinecraftServer server) {
        return Colony.respawnPoint(server).orElseGet(() -> {
            LevelData.RespawnData spawn = server.overworld().getRespawnData();
            return GlobalPos.of(spawn.dimension(), spawn.pos());
        });
    }

    /** Sends {@code pod}, at most {@code scatter} blocks from the destination. Empty when it went, or the reason it did not. */
    static Optional<Component> send(PodEntity pod, double scatter) {
        ServerLevel from = (ServerLevel) pod.level();
        MinecraftServer server = from.getServer();
        GlobalPos target = destination(server);
        ServerLevel to = server.getLevel(target.dimension());
        if (to == null || !pod.canUsePortal(true) || !pod.canTeleport(from, to)) {
            return Consumables.refusal("teleport_blocked");
        }
        PodCargo cargo = pod.cargo();
        if (!cargo.isReadable()) {
            // The bay cannot be emptied, and nothing mined may travel.
            return Consumables.refusal("cargo_unreadable");
        }
        if (PodStrongbox.readable(pod).isEmpty()) {
            // Nor can a strongbox whose state cannot be read (#1878): what it holds weighs as cargo.
            return Consumables.refusal("strongbox_unreadable");
        }
        // Everything that can refuse comes before the first change: a refused teleport moves nothing and keeps
        // the item.
        Optional<Vec3> spot = safeLanding(to, pod, target.pos(), scatter);
        if (spot.isEmpty()) {
            return Consumables.refusal("teleport_blocked");
        }
        Vec3 landing = spot.get();
        Vec3 departure = pod.position();
        Entity arrived = arrive(pod, to, landing).orElse(null);
        if (arrived == null) {
            return Consumables.refusal("teleport_blocked");
        }
        // The whole hold spills, not only the ore (SPEC section 11: you drop your cargo, and nothing mined teleports),
        // and the strongbox's locked slots with it, since they weigh as cargo (#1878). The saved hold travelled with
        // the pod (a crossing is a new entity), so it is the arriving pod's that empties. The fuel slot is fuel, not
        // cargo, and stays, as the tank's fuel does.
        if (arrived instanceof PodEntity moved) {
            List<ItemStack> spilled = new ArrayList<>(moved.cargo().takeAll(moved, HoldReason.TELEPORTED));
            spilled.addAll(PodStrongbox.takeAll(moved));
            for (ItemStack stack : spilled) {
                from.addFreshEntity(new ItemEntity(from, departure.x, departure.y, departure.z, stack));
            }
            RepairEvents.TELEPORTED.invoker().onTeleported(server, moved);
        }
        sound(from, departure);
        sound(to, landing);
        return Optional.empty();
    }

    /**
     * Moves {@code entity}, with whoever rides it, to {@code landing} in {@code to}, whose chunks are loaded already,
     * and holds the landing chunk until the riders' own tickets do (#1353, #1364). The teleporters and the pads go this
     * way. Empty, changing nothing, when vanilla refuses the move.
     */
    public static Optional<Entity> arrive(Entity entity, ServerLevel to, Vec3 landing) {
        settle(to);
        Entity arrived = entity.teleport(new TeleportTransition(
                to, landing, Vec3.ZERO, entity.getYRot(), entity.getXRot(), TeleportTransition.DO_NOTHING));
        if (arrived == null) {
            return Optional.empty();
        }
        // The look-up loaded the landing chunk with a ticket that lapses next tick, and the pilot's own tickets follow
        // only once its client answers the teleport: hold the chunk until then, as a tow holds a towed pod's (#1353).
        to.getChunkSource()
                .addTicketWithRadius(RepairRegistry.TELEPORT_ARRIVAL, arrived.chunkPosition(), ARRIVAL_RADIUS);
        arrived.getPassengersAndSelf().forEach(Entity::resetFallDistance);
        return Optional.of(arrived);
    }

    /** The teleporters' sound at {@code at}, for everyone near it. */
    public static void sound(ServerLevel level, Vec3 at) {
        level.playSound(null, at.x, at.y, at.z, DeepSound.TERMINAL_TELEPORT.event(), SoundSource.PLAYERS);
    }

    /**
     * Runs {@code level}'s queued chunk tasks, as a blocking chunk load on the server thread does, until none is left or
     * {@link #SETTLE_BUDGET_NANOS} has passed (#1364). The landing look-up loads a cold chunk to full, but the task that
     * tells the entity manager so is still queued, so the chunk's entity sections are hidden. A pod moved into a hidden
     * section stops being tracked: every client, its own pilot's included, is sent a remove-entity, and the pod comes back
     * with a fresh add on the next tick. Once that task has run, the section is tracked and the pod stays tracked across
     * the move.
     *
     * <p>The drain runs whatever the level's chunk executor holds, not only the landing chunk's task: other chunks'
     * status promotions, with their {@code CHUNK_LOAD}, {@code BLOCK_ENTITY_LOAD} and {@code ENTITY_LOAD} listeners. A
     * blocking chunk load on the server thread runs the same tasks, so call this only where such a load would be safe
     * too, never from inside one of those listeners.
     */
    private static void settle(ServerLevel level) {
        long deadline = System.nanoTime() + SETTLE_BUDGET_NANOS;
        while (System.nanoTime() - deadline < 0 && level.getChunkSource().pollTask()) {
            // pollTask ran one task.
        }
    }

    /**
     * A spot on the ground where the pod fits: at the destination's column, or for a scatter above 0 first
     * {@link #SCATTER_TRIES} random spots within {@code scatter} blocks of it. The look-up loads the chunk if it is not loaded.
     * Empty when no spot is free of blocks and of fluid in and under the pod.
     */
    private static Optional<Vec3> safeLanding(ServerLevel level, PodEntity pod, BlockPos destination, double scatter) {
        if (scatter > 0) {
            for (int attempt = 0; attempt < SCATTER_TRIES; attempt++) {
                double angle = level.getRandom().nextDouble() * 2 * Math.PI;
                double distance = level.getRandom().nextDouble() * scatter;
                Optional<Vec3> spot = fit(
                        level,
                        pod,
                        destination.getX() + 0.5 + Math.cos(angle) * distance,
                        destination.getZ() + 0.5 + Math.sin(angle) * distance,
                        destination.getY());
                if (spot.isPresent()) {
                    return spot;
                }
            }
        }
        return fit(level, pod, destination.getX() + 0.5, destination.getZ() + 0.5, destination.getY());
    }

    private static Optional<Vec3> fit(ServerLevel level, PodEntity pod, double x, double z, int nearY) {
        // An unloaded chunk answers every height with the bottom of the world, so load what the pod will stand
        // on first.
        AABB reach = pod.getDimensions(pod.getPose())
                .makeBoundingBox(new Vec3(x, nearY, z))
                .inflate(1.0);
        for (int chunkX = SectionPos.blockToSectionCoord(reach.minX);
                chunkX <= SectionPos.blockToSectionCoord(reach.maxX);
                chunkX++) {
            for (int chunkZ = SectionPos.blockToSectionCoord(reach.minZ);
                    chunkZ <= SectionPos.blockToSectionCoord(reach.maxZ);
                    chunkZ++) {
                level.getChunk(chunkX, chunkZ);
            }
        }
        BlockPos ground =
                level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, BlockPos.containing(x, nearY, z));
        Vec3 spot = new Vec3(x, ground.getY(), z);
        AABB box = pod.getDimensions(pod.getPose()).makeBoundingBox(spot);
        if (!level.noBlockCollision(pod, box)) {
            return Optional.empty();
        }
        // The block under the pod counts too: a pod set down on lava is lost.
        AABB wet = box.expandTowards(0, -1, 0);
        for (BlockPos cell : BlockPos.betweenClosed(
                BlockPos.containing(wet.minX, wet.minY, wet.minZ), BlockPos.containing(wet.maxX, wet.maxY, wet.maxZ))) {
            if (!level.getFluidState(cell).isEmpty()) {
                return Optional.empty();
            }
        }
        return Optional.of(spot);
    }
}
