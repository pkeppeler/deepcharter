package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * The colony strongbox's four locked slots (#1878), the layer 2 find set's reward. What a pilot puts in them is not in
 * the hold ({@link PodCargo}), so nothing that reads or takes from the hold reaches it: a Tally's sample, a jettison, a
 * terminal sale, a salvage. Its stacks weigh as cargo does ({@link PodEvents#EXTRA_MASS}). When the pod wrecks or is
 * written off they go home to the owner charter ({@link #sendHome}, which the plinth package's {@code FindSets}
 * answers); a teleport drops them with the hold (nothing mined teleports), and a scrap hands them to the scrapper.
 *
 * <p>The state is the pod's {@link #STATE} attachment: saved, not synced (the pod screen's slots carry what the client
 * sees), and carried across a breach with the pod. Saved data this build cannot read is kept and written back as it
 * was; the box then shows nothing and takes nothing, and its mass counts nothing, logged once.
 *
 * <p>The slots open while the part is fitted and works, and stay open while they still hold something after the part
 * is gone (moved to another pod, or void), so a pilot can always take out what is in them.
 *
 * @param slots exactly {@link #SLOTS} stacks, an empty stack for an empty slot
 */
public record PodStrongbox(List<ItemStack> slots) {
    public static final int VERSION = 1;
    /** How many locked slots the strongbox has. */
    public static final int SLOTS = 4;

    public static final PodStrongbox EMPTY = new PodStrongbox(Collections.nCopies(SLOTS, ItemStack.EMPTY));

    /**
     * The strongbox's contents are leaving a pod that is going down or going away (a wreck, a write-off): a listener
     * that records them for the pod's owner charter returns true, and the box is then emptied. With no listener that
     * takes them they stay in the box. A listener that throws is logged and counts as a no.
     */
    public static final Event<GoesHome> GOES_HOME =
            EventFactory.createArrayBacked(GoesHome.class, listeners -> (pod, stacks) -> {
                for (GoesHome listener : listeners) {
                    try {
                        if (listener.goHome(pod, stacks)) {
                            return true;
                        }
                    } catch (RuntimeException e) {
                        DeepCharter.LOGGER.error("Pod {}: a strongbox's way home failed", pod.getUUID(), e);
                    }
                }
                return false;
            });

    /** See {@link #GOES_HOME}. */
    @FunctionalInterface
    public interface GoesHome {
        /** True when {@code stacks} (copies) are now recorded for the owner of {@code pod}. */
        boolean goHome(PodEntity pod, List<ItemStack> stacks);
    }

    private static final MapCodec<PodStrongbox> BODY =
            RecordCodecBuilder.mapCodec(instance -> instance.group(ItemStack.OPTIONAL_CODEC
                            .listOf(SLOTS, SLOTS)
                            .fieldOf("slots")
                            .forGetter(PodStrongbox::slots))
                    .apply(instance, PodStrongbox::new));
    public static final Codec<Versioned<PodStrongbox>> CODEC = Versioned.codec(VERSION, BODY);

    public static final AttachmentType<Versioned<PodStrongbox>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_strongbox"),
            builder -> builder.initializer(() -> Versioned.of(EMPTY)).persistent(CODEC));

    public PodStrongbox {
        if (slots.size() != SLOTS) {
            throw new IllegalArgumentException("a strongbox has " + SLOTS + " slots, got " + slots.size());
        }
        slots = slots.stream().map(ItemStack::copy).toList();
    }

    /** Registers the strongbox's mass. Called from {@link PodInit}. */
    static void init() {
        PodEvents.EXTRA_MASS.register(PodStrongbox::mass);
    }

    /** True when the pod has a working strongbox: fitted, and counting for the pod's owner. Both sides. */
    public static boolean fitted(PodEntity pod) {
        return PodComponents.effectiveTier(pod, ComponentTrack.STRONGBOX) > 0;
    }

    /** What the box holds, each a copy, or empty when its saved state cannot be read (logged once). Never throws. */
    public static Optional<PodStrongbox> readable(PodEntity pod) {
        return Versioned.readable(pod, STATE);
    }

    /** Whether any slot holds something. */
    public boolean holdsAnything() {
        return slots.stream().anyMatch(stack -> !stack.isEmpty());
    }

    /** The stacks that are not empty, each a copy, in slot order. */
    public List<ItemStack> held() {
        return slots.stream()
                .filter(stack -> !stack.isEmpty())
                .map(ItemStack::copy)
                .toList();
    }

    /** This box with {@code stack} (a copy) in slot {@code index}. */
    public PodStrongbox with(int index, ItemStack stack) {
        List<ItemStack> next = new ArrayList<>(slots);
        next.set(index, stack.copy());
        return new PodStrongbox(next);
    }

    /**
     * Server only: empties the box and returns what it held, in slot order. Throws on unreadable state, which an
     * explicit move must not overwrite.
     */
    public static List<ItemStack> takeAll(PodEntity pod) {
        List<ItemStack> held = Versioned.orThrow(pod, STATE).held();
        Versioned.modifyOrThrow(pod, STATE, box -> EMPTY);
        return held;
    }

    /**
     * Sends what the box holds home ({@link #GOES_HOME}) and empties it, when a listener takes it; returns whether it
     * did. An empty box, and one whose state cannot be read (left as it was read), send nothing. Server only.
     */
    public static boolean sendHome(PodEntity pod) {
        Optional<PodStrongbox> box = readable(pod);
        if (box.isEmpty() || !box.get().holdsAnything()) {
            return false;
        }
        if (!GOES_HOME.invoker().goHome(pod, box.get().held())) {
            return false;
        }
        pod.setAttached(STATE, Versioned.of(EMPTY));
        return true;
    }

    /**
     * The mass the box's stacks add to the pod, as the hold's stacks do; nothing while its state cannot be read. The
     * pod screen's MASS readout adds it to the hold's.
     */
    public static float mass(PodEntity pod) {
        return readable(pod)
                .map(box -> (float) box.slots().stream()
                        .filter(stack -> !stack.isEmpty())
                        .mapToDouble(OreEncumbrance::podMassOf)
                        .sum())
                .orElse(0f);
    }
}
