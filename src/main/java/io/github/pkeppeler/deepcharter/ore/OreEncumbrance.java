package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodLiningTuning;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;

/**
 * Carried ore slows a player on foot (SPEC section 4), so that the pod is the hauler, and so does the solid fuel in a
 * pack (a {@link CargoWeight}, #1280). Ore in a shulker box or a bundle counts. A load too light to feel is carried
 * free ({@link OreTuning#slowdown}, #1952), so the status never shows for a slowdown no one notices.
 * This class is the one source of the slowdown: the Overburdened status ({@link OreRegistry#OVERBURDENED}) and the one-time line on a
 * player's first ore only show it (#853), and are set here from the same number, on the same tick.
 */
public final class OreEncumbrance {
    private static final Identifier LOAD = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "ore_load");

    /** The read mark that records the one-time line on a player's first ore (the player's {@code ReadMarks}, which also holds one-time hints). */
    public static final Identifier FIRST_PICKUP_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_ore");

    /** The read mark of the one-time line on a player's first load of solid fuel with no ore in it. */
    public static final Identifier FIRST_FUEL_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_fuel_load");

    /**
     * Mass that weighs on a player that is not ore: a Retained's grip (#916). Summed with the carried ore on the same tick, so the
     * slowdown, its cap and the Overburdened status stay one thing. A listener returns 0 for a player it does not weigh on, and never
     * throws: it runs for every player on every tick. It does not count toward the first-ore line.
     */
    public static final Event<ExtraMass> EXTRA_MASS =
            EventFactory.createArrayBacked(ExtraMass.class, listeners -> player -> {
                float total = 0f;
                for (ExtraMass listener : listeners) {
                    total += listener.of(player);
                }
                return total;
            });

    /** The load the Company put on each player, for this server run. */
    private static final Map<UUID, Float> GIVEN = new HashMap<>();

    private OreEncumbrance() {}

    /** One source of extra weight. */
    @FunctionalInterface
    public interface ExtraMass {
        float of(ServerPlayer player);
    }

    public static void init() {
        // Every rider's pack rides in a seat, so all it holds weighs on the pod's lift: ore, fuel and containers
        // (#1446). The bay holds only loose ore, never a pack's items, so nothing is counted twice.
        PodEvents.EXTRA_MASS.register(pod -> {
            float mass = 0f;
            for (Entity rider : pod.getPassengers()) {
                if (rider instanceof ServerPlayer player) {
                    mass += massAboard(player);
                }
            }
            return mass;
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> GIVEN.clear());
        ServerTickEvents.END_SERVER_TICK.register(
                server -> server.getPlayerList().getPlayers().forEach(OreEncumbrance::apply));
    }

    /**
     * Total mass the player carries, ore and every {@link CargoWeight}: every inventory slot, the offhand and armor included, and the
     * contents of containers.
     */
    public static float carriedMass(ServerPlayer player) {
        float mass = 0f;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            mass += massOf(player.getInventory().getItem(slot));
        }
        return mass;
    }

    /** What the player's pack weighs on a pod they ride in: {@link #podMassOf} of every slot. */
    private static float massAboard(ServerPlayer player) {
        float mass = 0f;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            mass += podMassOf(player.getInventory().getItem(slot));
        }
        return mass;
    }

    /**
     * What a stack weighs aboard a pod: {@link #massOf}, and mined rock and slag brick too (#2274), which weigh in the
     * hopper, the rack, the hold and a rider's pack but never slow a player on foot.
     */
    public static float podMassOf(ItemStack stack) {
        return weigh(stack, true);
    }

    /** What each item of {@code stack} weighs only aboard a pod: a mined block or a slag brick, else nothing. */
    static float podOnlyMass(ItemStack stack) {
        if (SlagBrick.isWasteRock(stack)) {
            return PodLiningTuning.DEFAULT.spoilMass();
        }
        return stack.is(SlagBrick.item()) ? PodLiningTuning.DEFAULT.brickMass() : 0f;
    }

    /**
     * The mass of a stack's own ore (at its {@link DrilledMass} when it has one) and weighted items, and of everything
     * inside it.
     */
    public static float massOf(ItemStack stack) {
        return weigh(stack, false);
    }

    private static float weigh(ItemStack stack, boolean aboard) {
        float mass = CargoWeight.of(stack)
                + OreRegistry.typeOf(stack)
                                .map(type -> DrilledMass.each(stack, type))
                                .orElse(0f)
                        * stack.getCount();
        if (aboard) {
            mass += podOnlyMass(stack) * stack.getCount();
        }
        ItemContainerContents container = stack.get(DataComponents.CONTAINER);
        if (container != null) {
            mass += (float) container
                    .nonEmptyItemCopyStream()
                    .mapToDouble(inside -> weigh(inside, aboard))
                    .sum();
        }
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            mass += (float) bundle.itemCopies()
                    .mapToDouble(inside -> weigh(inside, aboard))
                    .sum();
        }
        return mass;
    }

    /** A mass in tenths of a pod unit, rounded: the number the pod screen syncs, and what {@link #shown} writes out. */
    public static int tenths(float mass) {
        return Math.round(mass * 10f);
    }

    /**
     * A mass as the player reads it, from its {@code tenths}: pod units to a tenth, without a trailing ".0". The pod screen's Mass line
     * and the tooltip of every heavy item both write it this way, so the numbers a player adds up are the ones the pod's load is made of.
     */
    public static String shown(int tenths) {
        return tenths % 10 == 0
                ? Integer.toString(tenths / 10)
                : String.format(Locale.ROOT, "%d.%d", tenths / 10, tenths % 10);
    }

    private static void apply(ServerPlayer player) {
        // The slowdown is worked from the tenths the tooltip shows, so its percent is always the one these masses give.
        // EXTRA_MASS listeners never throw, and a value under nothing must not make this tick throw either.
        OreLoad load = new OreLoad(
                tenths(carriedMass(player)),
                tenths(Math.max(0f, EXTRA_MASS.invoker().of(player))));
        if (Versioned.readable(player, OreRegistry.ORE_LOAD)
                .filter(load::equals)
                .isEmpty()) {
            player.setAttached(OreRegistry.ORE_LOAD, Versioned.of(load));
        }
        double slowdown = OreTuning.DEFAULT.slowdown(load.mass());
        AttributeInstance speed = Objects.requireNonNull(
                player.getAttribute(Attributes.MOVEMENT_SPEED), "a player has no movement speed attribute");
        // Setting a modifier marks the attribute dirty, which sends a packet, even when the value is the same.
        AttributeModifier current = speed.getModifier(LOAD);
        if (slowdown <= 0) {
            if (current != null) {
                speed.removeModifier(LOAD);
            }
        } else if (current == null || current.amount() != -slowdown) {
            speed.addOrUpdateTransientModifier(
                    new AttributeModifier(LOAD, -slowdown, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        // A pod carries its pilot at its own speed, so a rider is not slowed and the status would say otherwise.
        showStatus(player, player.isPassenger() ? 0 : slowdown);
        // A load too light to slow is carried free, so the line that says it slows waits for one that does.
        if (slowdown > 0 && load.packTenths() > 0) {
            explainFirstLoad(player);
        }
    }

    /**
     * Shows the weight as an endless status whose level is the units of ore carried, one level for each {@code
     * massScale} of mass and no more than the cap allows. It shows its icon and no swirl particles (the icon says it);
     * its tooltip states the mass and the slowdown from {@link OreRegistry#ORE_LOAD}. It is set only when it differs,
     * because every change is a packet, and it is put back on the next tick if milk or a command cleared it.
     */
    private static void showStatus(ServerPlayer player, double slowdown) {
        MobEffectInstance shown = player.getEffect(OreRegistry.OVERBURDENED);
        if (slowdown <= 0) {
            if (shown != null) {
                player.removeEffect(OreRegistry.OVERBURDENED);
            }
            return;
        }
        OreTuning tuning = OreTuning.DEFAULT;
        int level = Math.max(1, (int) Math.round(slowdown / (tuning.slowdownPerMass() * tuning.massScale())));
        if (shown == null || shown.getAmplifier() != level - 1) {
            player.addEffect(new MobEffectInstance(
                    OreRegistry.OVERBURDENED, MobEffectInstance.INFINITE_DURATION, level - 1, false, false, true));
        }
    }

    /** Whether the player carries any ore, in a slot or inside a container or a bundle. */
    private static boolean carriesOre(Player player) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (holdsOre(player.getInventory().getItem(slot))) {
                return true;
            }
        }
        return false;
    }

    /**
     * What {@code player} carries now, and what of it lies {@code dropped} at their feet, came from the Company: the
     * line about the weight of fuel waits until they carry more than this.
     */
    public static void givenByTheCompany(ServerPlayer player, ItemStack dropped) {
        GIVEN.put(player.getUUID(), carriedMass(player) + massOf(dropped));
    }

    /** Whether {@code stack} is ore, or a shulker box or bundle with ore in it. */
    public static boolean holdsOre(ItemStack stack) {
        if (OreRegistry.typeOf(stack).isPresent()) {
            return true;
        }
        ItemContainerContents container = stack.get(DataComponents.CONTAINER);
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        return (container != null && container.nonEmptyItemCopyStream().anyMatch(OreEncumbrance::holdsOre))
                || (bundle != null && bundle.itemCopies().anyMatch(OreEncumbrance::holdsOre));
    }

    /**
     * Says once per player, and keeps that as a read mark, why they now move slowly: the ore line for a first ore, the
     * fuel line for a first load that has no ore in it. Says nothing when the marks cannot be read.
     */
    private static void explainFirstLoad(ServerPlayer player) {
        if (!ReadMarks.isReadable(player)) {
            return;
        }
        boolean carriesOre = carriesOre(player);
        // Fuel the Company has just put in their pack is not theirs to have explained.
        Float given = GIVEN.get(player.getUUID());
        if (!carriesOre && given != null && carriedMass(player) <= given) {
            return;
        }
        Identifier mark = carriesOre ? FIRST_PICKUP_MARK : FIRST_FUEL_MARK;
        if (ReadMarks.isRead(player, mark)) {
            return;
        }
        ReadMarks.mark(player, mark);
        player.sendSystemMessage(
                Component.translatable(carriesOre ? "deepcharter.ore.first_pickup" : "deepcharter.ore.first_fuel"));
    }
}
