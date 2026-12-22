package io.github.pkeppeler.deepcharter.hangar;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import java.util.Optional;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * The spare biofuel of a Mole issued at the motor pool (#2201, ADR 0213). A Mole that is nearly dry would drink a spare
 * in its fuel slot at once and need no can, so the spare is handed over at its owner's first sale instead: into the
 * slot of their Mole, or their pack when the slot cannot take it.
 */
public final class SpareFuel {
    /**
     * Whether a player still has their spare to come.
     *
     * @param owed true from the issue at the motor pool until the first sale
     */
    public record Owed(boolean owed) {
        static final MapCodec<Owed> BODY = RecordCodecBuilder.mapCodec(instance ->
                instance.group(Codec.BOOL.fieldOf("owed").forGetter(Owed::owed)).apply(instance, Owed::new));
    }

    private static final int VERSION = 1;

    /** Per player, saved and kept on death, never sent to a client. */
    public static final AttachmentType<Versioned<Owed>> OWED = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "spare_fuel"),
            builder -> builder.persistent(Versioned.codec(VERSION, Owed.BODY))
                    .copyOnDeath()
                    .initializer(() -> Versioned.of(new Owed(false))));

    private SpareFuel() {}

    static void register() {
        TerminalEvents.ACTED.register((server, type, player, action) -> {
            if (type == TerminalTypes.ORE_PROCESSOR
                    && (action.equals(OreProcessor.SELL_CARGO) || action.equals(OreProcessor.SELL_INVENTORY))) {
                give(server, player);
            }
        });
    }

    static void owe(ServerPlayer player) {
        if (Versioned.readable(player, OWED).isPresent()) {
            player.setAttached(OWED, Versioned.of(new Owed(true)));
        }
    }

    private static void give(MinecraftServer server, ServerPlayer player) {
        if (!Versioned.readable(player, OWED).map(Owed::owed).orElse(false)) {
            return;
        }
        player.setAttached(OWED, Versioned.of(new Owed(false)));
        Optional<PodEntity> mole = HangarData.readable(server)
                .flatMap(data -> data.slotOf(player.getUUID()))
                .flatMap(slot -> Hangar.podOf(server, slot.pod()))
                .filter(pod -> PodFuelSlot.isReadable(pod)
                        && PodFuelSlot.container(pod).isEmpty());
        if (mole.isPresent()) {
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
}
