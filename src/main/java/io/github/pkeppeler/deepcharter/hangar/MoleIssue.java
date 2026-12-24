package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterEvents;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.Pods;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.start.LaterStart;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The Company issues every player one Mole (#2196). In a world with a Haul Road a player near its motor pool gets
 * theirs there, nearly dry (#2201). Otherwise an online player on a charter who is due one ({@link
 * HangarData#isDue}) gets it in the hangar bay while they are in town ({@link HangarTuning#deliveryRadius}): at the end
 * of the tick in which they joined the charter, or else as soon as they are there and the bay has a free place. The
 * first one in a world is the derelict of the bay, MOLE-0001. It costs nothing and there is no other way to a
 * second free one: a write-off replaces the wreck, and every other loss is bought back at the console.
 */
public final class MoleIssue {
    /** How often, in ticks, a Mole that could not be issued at once is tried again: a second. */
    private static final int CHECK_TICKS = 20;

    /** Past a full pool, the bays whose front the overflow is looked for before: the west end, clear of the shaft. */
    private static final int OVERFLOW_BAYS = 2;

    /** How far out of those bays, in blocks: the middle of the road. */
    private static final int OVERFLOW_OUT = 7;

    /** Players told the bay is full, so they are told once a server run. */
    private static final Set<UUID> TOLD_FULL = new HashSet<>();

    /** Players told the motor pool is full, so they are told once a server run. */
    private static final Set<UUID> TOLD_POOL_FULL = new HashSet<>();

    /** Players told their Mole waits at the hangar, so they are told once a server run. */
    private static final Set<UUID> TOLD_AWAY = new HashSet<>();

    /** A charter's membership changed since the last check, so the next one runs at the end of this tick. */
    private static boolean membershipChanged;

    private MoleIssue() {}

    static void register() {
        CharterEvents.FOUNDED.register((server, charter) -> membershipChanged = true);
        CharterEvents.JOINED.register((server, charter, player) -> membershipChanged = true);
        CharterEvents.REVIVED.register((server, charter, director) -> membershipChanged = true);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (membershipChanged || server.getTickCount() % CHECK_TICKS == 0) {
                membershipChanged = false;
                Hangar.finishCondemned(server);
                server.getPlayerList().getPlayers().forEach(player -> issue(server, player));
                Hangar.labelMoles(server);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            TOLD_FULL.clear();
            TOLD_POOL_FULL.clear();
            TOLD_AWAY.clear();
        });
    }

    /**
     * Gives {@code player} the free Mole they are due, if they are due one and the bay can take it now; returns whether
     * it did. Never throws: unreadable records issue nothing.
     */
    // test-seam: tests issue a hire's Mole, and read whether it went, within the tick of their swapped-in records
    public static boolean issue(MinecraftServer server, ServerPlayer player) {
        Optional<HangarData> data = HangarData.readable(server);
        Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
        // A dead player's pack is not copied on respawn, so a Mole issued now would lose its spare fuel for good.
        if (!player.isAlive()
                || data.isEmpty()
                || charter.isEmpty()
                || !data.get().isDue(player.getUUID())) {
            return false;
        }
        Optional<HaulRoad> road = HaulRoad.of(server);
        // Only a player's first Mole stands in the pool: one for a write-off is put in the hangar.
        boolean first = data.get().isFirstIssue(player.getUUID());
        if (road.isPresent() && first && atMotorPool(player, road.get())) {
            return issueAtMotorPool(server, data.get(), charter.get(), player, road.get());
        }
        Optional<BlockPos> anchor = Colony.anchor(server, ColonyAnchor.HANGAR);
        // Until the bay's entities are loaded, a place in it cannot be told free, nor the derelict found.
        if (anchor.isPresent() && !inTown(player, anchor.get()) && TOLD_AWAY.add(player.getUUID())) {
            boolean down = road.isPresent() && first && nearerThePool(player, road.get(), anchor.get());
            player.sendSystemMessage(Component.translatable(
                    down ? "deepcharter.hangar.mole_waits_pool" : "deepcharter.hangar.mole_waits"));
        }
        if (anchor.isEmpty()
                || !inTown(player, anchor.get())
                || !server.overworld().isPositionEntityTicking(anchor.get())
                || !server.overworld().areEntitiesLoaded(ChunkPos.pack(anchor.get()))) {
            return false;
        }
        Optional<String> refusal = place(server, data.get(), charter.get(), player);
        if (refusal.equals(Optional.of("bay_full"))) {
            tellBayFull(player);
        }
        return refusal.isEmpty();
    }

    /** Tells {@code player}, once a server run, that their Mole waits for a free place in the bay. */
    static void tellBayFull(ServerPlayer player) {
        if (TOLD_FULL.add(player.getUUID())) {
            player.sendSystemMessage(Component.translatable("deepcharter.hangar.issue_waits"));
        }
    }

    private static boolean inTown(ServerPlayer player, BlockPos anchor) {
        return player.level() == player.level().getServer().overworld()
                && within(player, anchor, HangarTuning.DEFAULT.deliveryRadius());
    }

    private static boolean within(ServerPlayer player, BlockPos of, double reach) {
        double dx = player.getX() - of.getX();
        double dz = player.getZ() - of.getZ();
        return dx * dx + dz * dz <= reach * reach;
    }

    /** The middle of the row of bays. */
    private static BlockPos poolMiddle(HaulRoad road) {
        BlockPos first = road.stalls().getFirst().pos();
        BlockPos last = road.stalls().getLast().pos();
        return new BlockPos((first.getX() + last.getX()) / 2, first.getY(), (first.getZ() + last.getZ()) / 2);
    }

    private static boolean atMotorPool(ServerPlayer player, HaulRoad road) {
        return player.level() == player.level().getServer().overworld()
                && within(player, poolMiddle(road), HangarTuning.DEFAULT.motorPoolReach());
    }

    private static boolean nearerThePool(ServerPlayer player, HaulRoad road, BlockPos hangar) {
        BlockPos pool = poolMiddle(road);
        return player.position().distanceToSqr(Vec3.atBottomCenterOf(pool))
                < player.position().distanceToSqr(Vec3.atBottomCenterOf(hangar));
    }

    /**
     * Puts {@code owner}'s Mole in the first free bay of the motor pool, nearly dry (#2201), and past the bays on the
     * road before them when every bay is taken, so nobody waits for another to drive off. False, issuing nothing,
     * until the bays' entities are loaded.
     */
    private static boolean issueAtMotorPool(
            MinecraftServer server, HangarData data, Charter charter, ServerPlayer owner, HaulRoad road) {
        ServerLevel level = server.overworld();
        for (HaulRoad.Spot stall : road.stalls()) {
            if (!level.isPositionEntityTicking(stall.pos()) || !level.areEntitiesLoaded(ChunkPos.pack(stall.pos()))) {
                return false;
            }
        }
        if (!Serials.get(server).isReadable()) {
            return false;
        }
        Optional<Vec3> slot = Optional.empty();
        float facing = road.stalls().getFirst().facing().toYRot();
        for (int i = 0; i < road.stalls().size() && slot.isEmpty(); i++) {
            HaulRoad.Spot stall = road.stalls().get(i);
            Vec3 at = Vec3.atBottomCenterOf(stall.pos());
            // Nobody gets a pod built round them.
            if (Hangar.fits(level, at, Chassis.MOLE) && !playerIn(level, at)) {
                slot = Optional.of(at);
            }
        }
        for (int i = 0; i < OVERFLOW_BAYS && slot.isEmpty(); i++) {
            BlockPos before =
                    road.stalls().get(i).pos().relative(road.stalls().get(i).facing(), OVERFLOW_OUT);
            slot = Hangar.freeSlot(level, before, Chassis.MOLE, at -> !playerIn(level, at));
        }
        if (slot.isEmpty()) {
            if (TOLD_POOL_FULL.add(owner.getUUID())) {
                owner.sendSystemMessage(Component.translatable("deepcharter.hangar.pool_full"));
            }
            return false;
        }
        Vec3 at = slot.get();
        Optional<PodEntity> made =
                Pods.spawn(level, PodRegistry.POD, EntitySpawnReason.TRIGGERED, PodReason.ISSUED, spawned -> {
                    spawned.snapTo(at.x, at.y, at.z, facing, 0f);
                    PodComponents.register(spawned, charter.id());
                });
        if (made.isEmpty()) {
            return false;
        }
        PodEntity pod = made.get();
        pod.setFuel(HangarTuning.DEFAULT.motorPoolFuel());
        pod.setHull(HangarTuning.DEFAULT.motorPoolHull());
        String serial = record(data, charter, owner, pod);
        owner.sendSystemMessage(Component.translatable("deepcharter.hangar.issued_pool", serial));
        SpareFuel.owe(owner);
        HangarEvents.ISSUED.invoker().onIssued(server, owner, pod);
        return true;
    }

    private static boolean playerIn(ServerLevel level, Vec3 at) {
        AABB box = PodRegistry.typeOf(Chassis.MOLE).getDimensions().makeBoundingBox(at);
        return level.players().stream()
                .anyMatch(player ->
                        !player.isSpectator() && player.getBoundingBox().intersects(box));
    }

    /** Records {@code pod} as {@code owner}'s one Mole and {@code charter}'s pod, and answers its serial. */
    private static String record(HangarData data, Charter charter, ServerPlayer owner, PodEntity pod) {
        LostPods.readable(owner.level().getServer()).ifPresent(lost -> lost.forgetLastMole(owner.getUUID()));
        Optional<String> serial = PodComponents.registration(pod).map(PodComponents.Registration::serial);
        data.claim(owner.getUUID(), pod.getUUID(), false, serial);
        data.hold(charter.id(), pod.getUUID());
        DeepCharter.LOGGER.info(
                "Issued the Mole {} to player {} of charter {}", serial.orElseThrow(), owner.getUUID(), charter.id());
        return serial.orElseThrow();
    }

    /**
     * A charter is told of its first Mole, in a world with no Haul Road. With one, T01 and each player's own chat line
     * say where their Mole is, and one line for the whole crew would be wrong for some of them.
     */
    private static void announce(MinecraftServer server, Charter charter, ServerPlayer owner, PodEntity pod) {
        if (HaulRoad.of(server).isEmpty()) {
            Transmissions.fire(server, charter.id(), Hangar.MOLE_TRANSMISSION);
        }
        HangarEvents.ISSUED.invoker().onIssued(server, owner, pod);
    }

    /**
     * Puts a working Mole in the bay for {@code owner}, of {@code charter}, and records it as their one place; returns
     * why not, as the end of a {@code deepcharter.hangar.refusal} key, when it did not. Takes no money. The caller has
     * checked that the owner holds no place.
     */
    static Optional<String> place(MinecraftServer server, HangarData data, Charter charter, ServerPlayer owner) {
        Optional<BlockPos> anchor = Colony.anchor(server, ColonyAnchor.HANGAR);
        if (anchor.isEmpty()) {
            return Optional.of("no_bay");
        }
        if (!Serials.get(server).isReadable()) {
            return Optional.of("serials_unreadable");
        }
        ServerLevel level = server.overworld();
        Optional<PodEntity> derelict = derelictToIssue(server, data, anchor.get());
        PodEntity pod;
        if (derelict.isPresent()) {
            pod = derelict.get();
            PodComponents.register(pod, charter.id());
            PodEntity issued = pod;
            Pods.as(issued, PodReason.ISSUED, () -> Wrecks.restore(issued, issued.maxHull()));
        } else {
            Optional<Vec3> slot = Hangar.moleSlot(server, data, anchor.get());
            if (slot.isEmpty()) {
                return Optional.of("bay_full");
            }
            Optional<PodEntity> made =
                    Pods.spawn(level, PodRegistry.POD, EntitySpawnReason.TRIGGERED, PodReason.ISSUED, spawned -> {
                        spawned.setPos(slot.get());
                        PodComponents.register(spawned, charter.id());
                    });
            if (made.isEmpty()) {
                return Optional.of("pod_failed");
            }
            pod = made.get();
        }
        boolean first = data.isFirstIssue(owner.getUUID());
        String serial = record(data, charter, owner, pod);
        if (derelict.isPresent()) {
            data.setFounder(charter.id());
            data.markFounded();
        }
        // Chat, not the action bar: the player may be anywhere and should still find it when they look.
        boolean late = LaterStart.speaksFor(server, owner.getUUID());
        if (!late) {
            owner.sendSystemMessage(Component.translatable("deepcharter.hangar.issued", serial));
        }
        // It is what a first dive needs, and a later start's crew has those behind it.
        if (first && !late) {
            giveSpareFuel(owner);
        }
        announce(server, charter, owner, pod);
        return Optional.empty();
    }

    /**
     * A first Mole comes with spare biofuel in its owner's pack (#2254), what a first dive needs beyond a tank: the
     * player puts it in, so nothing refills the tank by itself. {@link SpareFuel} gives a road player theirs by this.
     */
    static void giveSpareFuel(ServerPlayer owner) {
        int count = HangarTuning.DEFAULT.spareBiofuel();
        int dropped = giveBiofuel(owner, count);
        Component key = Component.keybind("key.inventory");
        owner.sendSystemMessage(
                dropped == 0
                        ? Component.translatable("deepcharter.hangar.spare_fuel", count, key)
                        : Component.translatable("deepcharter.hangar.spare_fuel_dropped", count, dropped, key));
    }

    /**
     * Gives {@code owner} {@code count} biofuel: in the pack's rows first, then the hotbar, so it is not in hand at a
     * first boarding, where a click on the Mole with it feeds the tank instead. What does not fit drops at their feet
     * and stays until it is picked up, as it is given only once. Returns how many dropped.
     */
    private static int giveBiofuel(ServerPlayer owner, int count) {
        ItemStack fuel = new ItemStack(FuelRegistry.BIOFUEL, count);
        int rows = Inventory.getSelectionSize();
        for (int index = 0; index < Inventory.INVENTORY_SIZE && !fuel.isEmpty(); index++) {
            int slot = (rows + index) % Inventory.INVENTORY_SIZE;
            fuel = new Slot(owner.getInventory(), slot, 0, 0).safeInsert(fuel);
        }
        int dropped = fuel.getCount();
        // Fuel the Company hands out is not explained to them as a load of their own, on the ground or in the pack.
        OreEncumbrance.givenByTheCompany(owner, fuel);
        if (dropped > 0) {
            ItemEntity lying = owner.spawnAtLocation(owner.level(), fuel);
            if (lying != null) {
                lying.setUnlimitedLifetime();
            }
        }
        return dropped;
    }

    /**
     * The derelict Mole, if it is still the unrepaired derelict the hangar placed, near enough the bay to be handed
     * over. A world whose derelict was towed off, or whose founding is already under way, gets a new pod instead.
     */
    private static Optional<PodEntity> derelictToIssue(MinecraftServer server, HangarData data, BlockPos anchor) {
        HangarData.State state = data.state();
        if (state.founded() || state.founder().isPresent()) {
            return Optional.empty();
        }
        return state.derelict()
                .flatMap(id -> Hangar.podOf(server, id))
                .filter(pod -> Wrecks.isWreck(pod)
                        && PodComponents.registration(pod).isEmpty()
                        && pod.position().distanceTo(Vec3.atBottomCenterOf(anchor))
                                <= HangarTuning.DEFAULT.bayRadius());
    }
}
