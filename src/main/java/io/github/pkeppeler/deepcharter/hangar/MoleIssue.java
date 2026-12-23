package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterEvents;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.Serials;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * The Company issues every player one Mole (#2196). An online player on a charter who is due one ({@link
 * HangarData#isDue}) gets it in the hangar bay while they are in town ({@link HangarTuning#deliveryRadius}): at the end
 * of the tick in which they joined the charter, or else as soon as they are there and the bay has a free place. The
 * first one in a world is the derelict of the bay, MOLE-0001. It costs nothing and there is no other way to a
 * second free one: a write-off replaces the wreck, and every other loss is bought back at the console.
 */
public final class MoleIssue {
    /** How often, in ticks, a Mole that could not be issued at once is tried again: a second. */
    private static final int CHECK_TICKS = 20;

    /** Players told the bay is full, so they are told once a server run. */
    private static final Set<UUID> TOLD_FULL = new HashSet<>();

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
        Optional<BlockPos> anchor = Colony.anchor(server, ColonyAnchor.HANGAR);
        // Until the bay's entities are loaded, a place in it cannot be told free, nor the derelict found.
        if (anchor.isPresent() && !inTown(player, anchor.get()) && TOLD_AWAY.add(player.getUUID())) {
            player.sendSystemMessage(Component.translatable("deepcharter.hangar.mole_waits"));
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
        double dx = player.getX() - anchor.getX();
        double dz = player.getZ() - anchor.getZ();
        double reach = HangarTuning.DEFAULT.deliveryRadius();
        return player.level() == player.level().getServer().overworld() && dx * dx + dz * dz <= reach * reach;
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
            Wrecks.restore(pod, pod.maxHull());
        } else {
            Optional<Vec3> slot = Hangar.freeSlot(level, anchor.get(), Chassis.MOLE);
            if (slot.isEmpty()) {
                return Optional.of("bay_full");
            }
            pod = PodRegistry.POD.create(level, EntitySpawnReason.TRIGGERED);
            if (pod == null) {
                return Optional.of("pod_failed");
            }
            pod.setPos(slot.get());
            PodComponents.register(pod, charter.id());
            if (!level.addFreshEntity(pod)) {
                return Optional.of("pod_failed");
            }
        }
        boolean first = data.isFirstIssue(owner.getUUID());
        data.claim(
                owner.getUUID(),
                pod.getUUID(),
                false,
                PodComponents.registration(pod).map(PodComponents.Registration::serial));
        data.hold(charter.id(), pod.getUUID());
        if (derelict.isPresent()) {
            data.setFounder(charter.id());
            data.markFounded();
        }
        String serial = PodComponents.registration(pod).orElseThrow().serial();
        DeepCharter.LOGGER.info("Issued the Mole {} to player {} of charter {}", serial, owner.getUUID(), charter.id());
        // Chat, not the action bar: the player may be anywhere and should still find it when they look.
        owner.sendSystemMessage(Component.translatable("deepcharter.hangar.issued", serial));
        if (first) {
            giveSpareFuel(owner);
        }
        Transmissions.fire(server, charter.id(), Hangar.MOLE_TRANSMISSION);
        HangarEvents.ISSUED.invoker().onIssued(server, owner, pod);
        return Optional.empty();
    }

    /**
     * A first Mole comes with spare biofuel in its owner's pack (#2254), what a first dive needs beyond a tank: the
     * player puts it in, so nothing refills the tank by itself. What a full pack cannot take drops at their feet, and
     * stays until it is picked up: it is given only once.
     */
    private static void giveSpareFuel(ServerPlayer owner) {
        int count = HangarTuning.DEFAULT.spareBiofuel();
        int dropped = count - pack(owner.getInventory(), count);
        Component key = Component.keybind("key.inventory");
        if (dropped == 0) {
            owner.sendSystemMessage(Component.translatable("deepcharter.hangar.spare_fuel", count, key));
            return;
        }
        ItemEntity lying = owner.spawnAtLocation(owner.level(), new ItemStack(FuelRegistry.BIOFUEL, dropped));
        if (lying != null) {
            lying.setUnlimitedLifetime();
        }
        owner.sendSystemMessage(Component.translatable("deepcharter.hangar.spare_fuel_dropped", count, dropped, key));
    }

    /**
     * Puts up to {@code count} biofuel in the pack's rows, then in the hotbar; returns how many went in. The hotbar is
     * last, so the fuel is not in hand at the first boarding: a click on the Mole with it feeds the tank instead.
     */
    private static int pack(Inventory inventory, int count) {
        ItemStack fuel = new ItemStack(FuelRegistry.BIOFUEL, count);
        int rows = Inventory.getSelectionSize();
        for (int index = 0; index < Inventory.INVENTORY_SIZE && !fuel.isEmpty(); index++) {
            int slot = (rows + index) % Inventory.INVENTORY_SIZE;
            ItemStack held = inventory.getItem(slot);
            if (held.isEmpty()) {
                inventory.setItem(slot, fuel.split(fuel.getMaxStackSize()));
            } else if (ItemStack.isSameItemSameComponents(held, fuel)) {
                int moved = Math.max(0, Math.min(fuel.getCount(), held.getMaxStackSize() - held.getCount()));
                held.grow(moved);
                fuel.shrink(moved);
            }
        }
        return count - fuel.getCount();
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
