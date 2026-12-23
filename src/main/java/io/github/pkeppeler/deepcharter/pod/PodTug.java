package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

/**
 * The rescue tug's own rules (#1627, ADR 0129), beside the ones the parts it shares with every pod ask of it: its tank
 * and what it carries here; no drill in {@link PodDrill}; one tow load for every pod in {@link PodTowing}; only a fuel
 * tank part in {@link Chassis#takes}; lost, not wrecked, in the wreck feature; bought and docked at the hangar.
 * It burns fuel as any pod does and strands when it runs dry.
 */
public final class PodTug {
    public static final int VERSION = 1;

    /** Ticks between two lines of the same refusal to the pilot, as the drill's own refusals do. */
    private static final int LINE_TICKS = 40;

    /**
     * Whether the tug has left the hangar bay since it was bought: only a tug that has been out docks when it comes
     * back, so a pilot who climbs in and out in the bay does not lose it.
     */
    public record State(boolean launched) {
        public static final State NEW = new State(false);
        public static final MapCodec<State> BODY =
                Codec.BOOL.fieldOf("launched").xmap(State::new, State::launched);
    }

    /**
     * Saved, not synced: only the hangar reads it, on the server. Unreadable (a newer build's version) reads as not
     * launched, so such a tug never docks; it can still be flown, refuelled and towed, and lost.
     */
    public static final AttachmentType<Versioned<State>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "tug"),
            builder -> builder.persistent(Versioned.codec(VERSION, State.BODY))
                    .initializer(() -> Versioned.of(State.NEW)));

    private PodTug() {}

    /** Tugs to remove at the end of this server tick. Weak, so a tug that goes another way holds nothing. */
    private static final Set<PodEntity> RETIRING =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    static void init() {
        PodStats.MODIFY.register(PodStats.BASE, (pod, stats) -> pod.chassis().isTug() ? withTank(stats) : stats);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            List<PodEntity> due;
            synchronized (RETIRING) {
                due = List.copyOf(RETIRING);
                RETIRING.clear();
            }
            due.stream().filter(tug -> !tug.isRemoved()).forEach(PodEntity::discard);
        });
    }

    /**
     * Server only: the tug leaves the world for good (it docks, or is lost). What it carries drops where it stands
     * ({@link #spill}), the pods it tows come off the cable, and it is removed at the end of this server tick, so the
     * listeners still running on it this tick see it whole. Its riders are the caller's.
     */
    public static void retire(PodEntity tug) {
        if (!tug.chassis().isTug() || tug.level().isClientSide()) {
            throw new IllegalArgumentException("only a server's rescue tug retires: " + tug);
        }
        spill(tug);
        PodTowing.releaseTowed(tug);
        RETIRING.add(tug);
    }

    /** Whether the tug's tow cable is still in its hold: without it the tug is not paid back (#2271). */
    public static boolean hasCable(PodEntity tug) {
        return tug.cargo().holds(PodRegistry.TOW_CABLE);
    }

    /** Whether the tug leaves the world at the end of this tick: it has docked or been lost. */
    public static boolean retiring(PodEntity tug) {
        return RETIRING.contains(tug);
    }

    /**
     * Server only: the hangar takes a parked, empty tug back (#2271). Its tow cable goes with it, so that a tug paid
     * back leaves nothing to keep; whatever else it carries drops where it stood. It is removed at once, so its place
     * is free in the same tick.
     */
    public static void takeBack(PodEntity tug) {
        if (!tug.chassis().isTug() || tug.level().isClientSide()) {
            throw new IllegalArgumentException("only a server's rescue tug is taken back: " + tug);
        }
        if (tug.cargo().isReadable()) {
            tug.cargo().takeOne(tug, PodRegistry.TOW_CABLE);
        }
        spill(tug);
        tug.discard();
    }

    /**
     * A tug's stats: its tank is {@link TugTuning#tankShare} of what the same stats give a Mole. A share, so it does
     * not matter whether the fuel tank part has scaled the tank before or after.
     */
    public static PodStats withTank(PodStats stats) {
        return stats.withTankLitres(stats.tankLitres() * TugTuning.DEFAULT.tankShare());
    }

    /**
     * True once the tug has left the hangar bay. Unreadable state reads as not yet (logged once), so such a tug never
     * docks.
     */
    public static boolean launched(PodEntity pod) {
        return Versioned.readable(pod, STATE).map(State::launched).orElse(false);
    }

    /** Server only: records that the tug has left the bay. Unreadable state is left alone (logged once by the read). */
    public static void markLaunched(PodEntity pod) {
        if (Versioned.readable(pod, STATE).filter(state -> !state.launched()).isPresent()) {
            Versioned.modifyOrThrow(pod, STATE, state -> new State(true));
        }
    }

    /**
     * Server only: what the tug carries, its hold and its fuel slot, dropped where it stands, before it leaves the
     * world for good (it docks, or is lost), so nothing a player put in it vanishes. Unreadable cargo is left alone, as
     * the cargo's own load refused it.
     */
    private static void spill(PodEntity tug) {
        List<ItemStack> spilled = new ArrayList<>();
        if (tug.cargo().isReadable()) {
            spilled.addAll(tug.cargo().takeAll(tug));
        }
        if (PodFuelSlot.isReadable(tug)) {
            Container slot = PodFuelSlot.container(tug);
            ItemStack fuel = slot.removeItemNoUpdate(0);
            slot.setChanged();
            if (!fuel.isEmpty()) {
                spilled.add(fuel);
            }
        }
        for (ItemStack stack : spilled) {
            tug.level().addFreshEntity(new ItemEntity(tug.level(), tug.getX(), tug.getY() + 0.5, tug.getZ(), stack));
        }
    }

    /** Tells the pilot, now and then while it holds, that the tug has no drill. */
    static void refuseDrill(PodEntity pod) {
        if (pod.getControllingPassenger() instanceof ServerPlayer pilot && pod.tickCount % LINE_TICKS == 0) {
            pilot.sendOverlayMessage(Component.translatable("deepcharter.pod.tug.no_drill"));
        }
    }
}
