package io.github.pkeppeler.deepcharter.hangar;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.surface.SalvageLots;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import java.util.Optional;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

/**
 * What a player with a Mole from the motor pool is still owed (#2201, ADR 0213). When that Mole first stands on the pad
 * of the lit town its owner is handed the spare biofuel, in their pack: nothing fills a tank by itself. Until then the
 * hauler gives another can, a few times, to one whose Mole was never fuelled.
 */
public final class SpareFuel {
    /**
     * Where a player with a pool Mole stands.
     *
     * @param owed     true from the issue at the motor pool until the spare is handed over
     * @param fuelled  true once that Mole has been seen with more fuel than it was issued with
     * @param heldLot  true from the grant of a salvage lot to a player bound for the pool until they are told of it
     * @param canAfter the game time from which the hauler has another can again
     * @param past     true once the Mole has been driven well past the old shaft towards town
     * @param low      whether the Mole's tank was under the low-fuel mark when it was last seen
     * @param dry      whether it was empty when last seen
     */
    public record Owed(
            boolean owed, boolean fuelled, boolean heldLot, long canAfter, boolean past, boolean low, boolean dry) {
        static final MapCodec<Owed> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Codec.BOOL.fieldOf("owed").forGetter(Owed::owed),
                        Codec.BOOL.fieldOf("fuelled").forGetter(Owed::fuelled),
                        Codec.BOOL.fieldOf("held_lot").forGetter(Owed::heldLot),
                        Codec.LONG.fieldOf("can_after").forGetter(Owed::canAfter),
                        Codec.BOOL.fieldOf("past").forGetter(Owed::past),
                        Codec.BOOL.fieldOf("low").forGetter(Owed::low),
                        Codec.BOOL.fieldOf("dry").forGetter(Owed::dry))
                .apply(instance, Owed::new));

        private static final Owed NONE = new Owed(false, false, false, 0, false, false, false);

        private Owed fromThePool() {
            return new Owed(true, false, heldLot, canAfter, false, false, false);
        }

        private Owed seenFuelled() {
            return new Owed(owed, true, heldLot, canAfter, past, low, dry);
        }

        private Owed settled() {
            return new Owed(false, fuelled, heldLot, canAfter, past, low, dry);
        }

        private Owed gonePast() {
            return new Owed(owed, fuelled, heldLot, canAfter, true, low, dry);
        }

        private Owed seenTank(boolean isLow, boolean isDry) {
            return new Owed(owed, fuelled, heldLot, canAfter, past, isLow, isDry);
        }

        private Owed withHeldLot(boolean held) {
            return new Owed(owed, fuelled, held, canAfter, past, low, dry);
        }

        private Owed withCanAfter(long time) {
            return new Owed(owed, fuelled, heldLot, time, past, low, dry);
        }
    }

    private static final int VERSION = 1;

    /** How often, in ticks, an owed spare is checked for: a second. */
    private static final int CHECK_TICKS = 20;

    private static final int TICKS_PER_MINUTE = 20 * 60;

    /** A Mole this far east of the old shaft, in blocks, has left it for town. */
    private static final int PAST_THE_SHAFT = 48;

    /** Per player, saved and kept on death, never sent to a client. */
    public static final AttachmentType<Versioned<Owed>> OWED = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "spare_fuel"),
            builder -> builder.persistent(Versioned.codec(VERSION, Owed.BODY))
                    .copyOnDeath()
                    .initializer(() -> Versioned.of(Owed.NONE)));

    private SpareFuel() {}

    static void register() {
        // A pool Mole faces the road and its owner walks up facing away from it: turned to the pod's front, they look
        // out of the cab and not at its back wall.
        PodEvents.BOARDED.register((pod, player) -> {
            if (onTheRoad(player)) {
                player.forceSetRotation(pod.getYRot(), false, 0f, false);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % CHECK_TICKS == 0) {
                server.getPlayerList().getPlayers().forEach(player -> hand(server, player));
            }
        });
    }

    /** Whether {@code player} has a Mole from the motor pool that has not yet stood in the lit town. */
    public static boolean onTheRoad(ServerPlayer player) {
        return Versioned.readable(player, OWED).map(Owed::owed).orElse(false);
    }

    /** Whether the pool Mole of {@code player} has been seen fuelled. */
    public static boolean fuelled(ServerPlayer player) {
        return Versioned.readable(player, OWED).map(Owed::fuelled).orElse(false);
    }

    /** Whether the pool Mole of {@code player} has been driven well past the old shaft. */
    public static boolean pastTheShaft(ServerPlayer player) {
        return Versioned.readable(player, OWED).map(Owed::past).orElse(false);
    }

    /** Whether the pool Mole of {@code player} had an empty tank when last seen. */
    public static boolean dry(ServerPlayer player) {
        return Versioned.readable(player, OWED).map(Owed::dry).orElse(false);
    }

    /** Whether the Mole of {@code player} is at the motor pool, or will be when they reach it. Never throws. */
    public static boolean headsForThePool(MinecraftServer server, ServerPlayer player) {
        return HaulRoad.of(server).isPresent()
                && (onTheRoad(player)
                        || HangarData.readable(server)
                                .map(data -> data.isFirstIssue(player.getUUID()))
                                .orElse(false));
    }

    /** {@code player} has a salvage lot to be told of once they stand in the lit town. */
    public static void holdLot(ServerPlayer player) {
        Versioned.readable(player, OWED).ifPresent(spare -> set(player, spare.withHeldLot(true)));
    }

    /** The minutes, rounded up, until the hauler has another can for {@code player}; 0 when it has one now. */
    public static long minutesToNextCan(ServerPlayer player) {
        long now = player.level().getServer().overworld().getGameTime();
        long wait = Versioned.readable(player, OWED).map(Owed::canAfter).orElse(0L) - now;
        return wait <= 0 ? 0 : (wait + TICKS_PER_MINUTE - 1) / TICKS_PER_MINUTE;
    }

    /** Records that the hauler has just replaced a can of {@code player}. */
    public static void replacedCan(ServerPlayer player) {
        long next = player.level().getServer().overworld().getGameTime()
                + (long) HangarTuning.DEFAULT.canMinutes() * TICKS_PER_MINUTE;
        Versioned.readable(player, OWED).ifPresent(spare -> set(player, spare.withCanAfter(next)));
    }

    /**
     * Whether the hauler has another can for {@code player}: a member whose pool Mole is still to be issued, or was
     * is theirs and was never fuelled, or is low on fuel: so no lost can and no wrong turn strands anyone, and a Mole with
     * fuel gets none. There is no limit on how many; how soon is
     * {@link #minutesToNextCan}. Never throws.
     */
    public static boolean mayReplaceCan(MinecraftServer server, ServerPlayer player) {
        // A Mole is issued to a charter's member only.
        if (Charters.readableCharterOf(server, player.getUUID()).isEmpty()) {
            return false;
        }
        Optional<Owed> spare = Versioned.readable(player, OWED);
        Optional<HangarData> data = HangarData.readable(server);
        if (spare.isEmpty() || data.isEmpty()) {
            return false;
        }
        return data.get().slotOf(player.getUUID()).isEmpty()
                ? data.get().isFirstIssue(player.getUUID())
                : spare.get().owed()
                        && (!spare.get().fuelled()
                                || Hangar.podOf(
                                                server,
                                                data.get()
                                                        .slotOf(player.getUUID())
                                                        .orElseThrow()
                                                        .pod())
                                        .map(mole -> PodFuel.isLow(mole.fuel()))
                                        // Not loaded: a player back at the hauler may have left it far behind.
                                        .orElse(spare.get().low()));
    }

    /** Records that {@code player} has a Mole in the pool. */
    static void owe(ServerPlayer player) {
        Versioned.readable(player, OWED).ifPresent(spare -> set(player, spare.fromThePool()));
    }

    /**
     * What a player is owed on reaching the lit town: the word of their salvage lot, on foot or seated, whatever became
     * of their Mole; and the spare, once their Mole stands on the pad: the moment before their own first dive, whoever
     * sold what. A Mole that is no longer theirs is owed no spare. Never throws.
     */
    // test-seam: tests hand it over within the tick of their swapped-in records
    public static void hand(MinecraftServer server, ServerPlayer player) {
        Optional<Owed> read = Versioned.readable(player, OWED);
        if (read.isEmpty()) {
            return;
        }
        Owed now = read.get();
        if (now.heldLot() && inLitTown(server, player)) {
            now = now.withHeldLot(false);
            set(player, now);
            SalvageLots.tell(player);
        }
        Optional<HangarData> data = HangarData.readable(server);
        if (!now.owed() || data.isEmpty()) {
            return;
        }
        Optional<HangarData.Slot> slot = data.get().slotOf(player.getUUID());
        if (slot.isEmpty()) {
            set(player, now.settled());
            return;
        }
        Optional<PodEntity> mole = Hangar.podOf(server, slot.get().pod());
        if (mole.isEmpty()) {
            return;
        }
        if (!now.fuelled() && mole.get().fuel() > HangarTuning.DEFAULT.motorPoolFuel()) {
            now = now.seenFuelled();
            set(player, now);
        }
        boolean low = PodFuel.isLow(mole.get().fuel());
        boolean dry = mole.get().stranded();
        if (low != now.low() || dry != now.dry()) {
            now = now.seenTank(low, dry);
            set(player, now);
        }
        double east = mole.get().getX();
        if (!now.past()
                && HaulRoad.of(server)
                        .filter(road -> east > road.shaft().getX() + PAST_THE_SHAFT)
                        .isPresent()) {
            now = now.gonePast();
            set(player, now);
        }
        if (!inLitTown(server, mole.get())) {
            return;
        }
        set(player, now.settled());
        handOver(player);
    }

    private static void set(ServerPlayer player, Owed owed) {
        player.setAttached(OWED, Versioned.of(owed));
    }

    /**
     * Into the pack, never into the tank or the slot: fuel is the player's to manage (user decision of 2026-12-23). The
     * line says when and how to use it, and the hint about its weight waits until they pick some up themselves.
     */
    private static void handOver(ServerPlayer player) {
        int count = HangarTuning.DEFAULT.spareBiofuel();
        ItemStack stack = new ItemStack(FuelRegistry.BIOFUEL, count);
        // The pack takes what it can; the rest drops at the player's feet.
        player.getInventory().add(stack);
        int left = stack.getCount();
        OreEncumbrance.givenByTheCompany(player, stack);
        Component key = Component.keybind("key.inventory");
        if (left == 0) {
            player.sendSystemMessage(Component.translatable("deepcharter.hangar.spare_fuel_pack", count, key));
            return;
        }
        player.spawnAtLocation(player.level(), stack);
        player.sendSystemMessage(
                left == count
                        ? Component.translatable("deepcharter.hangar.spare_fuel_at_feet", left, key)
                        : Component.translatable("deepcharter.hangar.spare_fuel_dropped", count - left, left, key));
    }

    private static boolean inLitTown(MinecraftServer server, Entity at) {
        TownPower power = TownPower.get(server);
        double half = ColonyTuning.DEFAULT.padSize() / 2.0;
        return power.isReadable()
                && power.powered()
                && at.level() == server.overworld()
                && Colony.placed(server)
                        .filter(colony -> Math.abs(at.getX() - colony.center().getX()) <= half
                                && Math.abs(at.getZ() - colony.center().getZ()) <= half)
                        .isPresent();
    }
}
