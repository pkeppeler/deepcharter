package io.github.pkeppeler.deepcharter.hangar;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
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
     * @param owed    true from the issue at the motor pool until the spare is handed over
     * @param fuelled true once that Mole has been seen with more fuel than it was issued with
     */
    public record Owed(boolean owed, boolean fuelled) {
        static final MapCodec<Owed> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Codec.BOOL.fieldOf("owed").forGetter(Owed::owed),
                        Codec.BOOL.fieldOf("fuelled").forGetter(Owed::fuelled))
                .apply(instance, Owed::new));

        private static final Owed NONE = new Owed(false, false);

        private Owed fromThePool() {
            return new Owed(true, false);
        }

        private Owed seenFuelled() {
            return new Owed(owed, true);
        }

        private Owed settled() {
            return new Owed(false, fuelled);
        }
    }

    private static final int VERSION = 1;

    /** How often, in ticks, an owed spare is checked for: a second. */
    private static final int CHECK_TICKS = 20;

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

    /** Whether the Mole of {@code player} is at the motor pool, or will be when they reach it. Never throws. */
    public static boolean headsForThePool(MinecraftServer server, ServerPlayer player) {
        return onTheRoad(player)
                || HangarData.readable(server)
                        .map(data -> data.isFirstIssue(player.getUUID()))
                        .orElse(false);
    }

    /**
     * Whether the hauler has another can for {@code player}: a member whose pool Mole is still to be issued, or was
     * never fuelled and is still theirs. There is no limit, so no lost can strands anyone. Never throws.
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
                : spare.get().owed() && !spare.get().fuelled();
    }

    /** Records that {@code player} has a Mole in the pool. */
    static void owe(ServerPlayer player) {
        Versioned.readable(player, OWED).ifPresent(spare -> set(player, spare.fromThePool()));
    }

    /**
     * Gives {@code player} the spare they are owed once their Mole stands on the pad of a town that has power: the
     * moment before their own first dive, whoever sold what. A Mole that is no longer theirs is owed nothing. Never
     * throws.
     */
    // test-seam: tests hand it over within the tick of their swapped-in records
    public static void hand(MinecraftServer server, ServerPlayer player) {
        Optional<Owed> spare = Versioned.readable(player, OWED).filter(Owed::owed);
        Optional<HangarData> data = HangarData.readable(server);
        if (spare.isEmpty() || data.isEmpty()) {
            return;
        }
        Optional<HangarData.Slot> slot = data.get().slotOf(player.getUUID());
        if (slot.isEmpty()) {
            set(player, spare.get().settled());
            return;
        }
        Optional<PodEntity> mole = Hangar.podOf(server, slot.get().pod());
        if (mole.isEmpty()) {
            return;
        }
        Owed now = spare.get();
        if (!now.fuelled() && mole.get().fuel() > HangarTuning.DEFAULT.motorPoolFuel()) {
            now = now.seenFuelled();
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
        OreEncumbrance.givenByTheCompany(player);
        Component key = Component.keybind("key.inventory");
        if (left == 0) {
            player.sendSystemMessage(Component.translatable("deepcharter.hangar.spare_fuel_pack", count, key));
        } else {
            player.spawnAtLocation(player.level(), stack);
            player.sendSystemMessage(
                    Component.translatable("deepcharter.hangar.spare_fuel_dropped", count - left, left, key));
        }
        SalvageLots.tell(player);
    }

    private static boolean inLitTown(MinecraftServer server, PodEntity pod) {
        TownPower power = TownPower.get(server);
        double half = ColonyTuning.DEFAULT.padSize() / 2.0;
        return power.isReadable()
                && power.powered()
                && pod.level() == server.overworld()
                && Colony.placed(server)
                        .filter(colony -> Math.abs(pod.getX() - colony.center().getX()) <= half
                                && Math.abs(pod.getZ() - colony.center().getZ()) <= half)
                        .isPresent();
    }
}
