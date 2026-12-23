package io.github.pkeppeler.deepcharter.hangar;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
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
 * The spare biofuel of a Mole issued at the motor pool (#2201, ADR 0213). A Mole that is nearly dry would drink a spare
 * in its fuel slot at once and need no can, and a spare handed over before the drive to town would be burned on it.
 * So it is handed over when the owner's Mole first stands on the pad of the lit town: into its slot, or the owner's
 * pack when the slot cannot take it.
 */
public final class SpareFuel {
    /**
     * Whether a player still has their spare to come.
     *
     * @param owed    true from the issue at the motor pool until the spare is handed over
     * @param fuelled true once that Mole has been seen with more fuel than it was issued with
     */
    public record Owed(boolean owed, boolean fuelled) {
        static final MapCodec<Owed> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Codec.BOOL.fieldOf("owed").forGetter(Owed::owed),
                        Codec.BOOL.fieldOf("fuelled").forGetter(Owed::fuelled))
                .apply(instance, Owed::new));
    }

    private static final int VERSION = 1;

    /** How often, in ticks, an owed spare is checked for: a second. */
    private static final int CHECK_TICKS = 20;

    /** Per player, saved and kept on death, never sent to a client. */
    public static final AttachmentType<Versioned<Owed>> OWED = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "spare_fuel"),
            builder -> builder.persistent(Versioned.codec(VERSION, Owed.BODY))
                    .copyOnDeath()
                    .initializer(() -> Versioned.of(new Owed(false, false))));

    private SpareFuel() {}

    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % CHECK_TICKS == 0) {
                server.getPlayerList().getPlayers().forEach(player -> hand(server, player));
            }
        });
    }

    /**
     * Whether {@code player} has a Mole from the motor pool that has neither been fuelled nor stood in the lit town.
     */
    public static boolean neverFuelled(ServerPlayer player) {
        return Versioned.readable(player, OWED)
                .map(spare -> spare.owed() && !spare.fuelled())
                .orElse(false);
    }

    static void owe(ServerPlayer player) {
        if (Versioned.readable(player, OWED).isPresent()) {
            player.setAttached(OWED, Versioned.of(new Owed(true, false)));
        }
    }

    /**
     * Gives {@code player} the spare they are owed once their Mole stands on the pad of a town that has power: the
     * moment before their own first dive, whoever sold what. Never throws.
     */
    // test-seam: tests hand it over within the tick of their swapped-in records
    public static void hand(MinecraftServer server, ServerPlayer player) {
        Optional<Owed> spare = Versioned.readable(player, OWED).filter(Owed::owed);
        if (spare.isEmpty()) {
            return;
        }
        Optional<PodEntity> mole = HangarData.readable(server)
                .flatMap(data -> data.slotOf(player.getUUID()))
                .flatMap(slot -> Hangar.podOf(server, slot.pod()));
        if (mole.isPresent() && !spare.get().fuelled() && mole.get().fuel() > HangarTuning.DEFAULT.motorPoolFuel()) {
            player.setAttached(OWED, Versioned.of(new Owed(true, true)));
        }
        if (mole.filter(pod -> inLitTown(server, pod)).isEmpty()) {
            return;
        }
        player.setAttached(OWED, Versioned.of(new Owed(false, false)));
        if (PodFuelSlot.isReadable(mole.get())
                && PodFuelSlot.container(mole.get()).isEmpty()) {
            MoleIssue.stockSpareFuel(mole.get(), player);
            return;
        }
        int count = HangarTuning.DEFAULT.spareBiofuel();
        ItemStack stack = new ItemStack(FuelRegistry.BIOFUEL, count);
        if (!player.getInventory().add(stack)) {
            player.spawnAtLocation(player.level(), stack);
        }
        player.sendSystemMessage(Component.translatable("deepcharter.hangar.spare_fuel_pack", count));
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
