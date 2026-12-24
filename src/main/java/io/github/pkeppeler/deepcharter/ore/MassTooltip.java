package io.github.pkeppeler.deepcharter.ore;

import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * The "Mass N" line of a heavy item's tooltip (#1538): what {@link OreEncumbrance#massOf} counts for the whole stack (an ore at its
 * {@link DrilledMass} when it has one, a fuel at its {@link CargoWeight} times its count), written by {@link OreEncumbrance#shown}, as
 * the pod screen writes the hold. A tooltip provider is not handed the stack, so the client adds this line from the tooltip event.
 */
public final class MassTooltip {
    private MassTooltip() {}

    /** The line for {@code stack}, or empty when it is neither ore nor weighed as {@link CargoWeight#of} does. */
    public static Optional<Component> line(ItemStack stack) {
        // Mined rock and slag brick weigh only aboard a pod (#2274), and the line says so.
        if (OreEncumbrance.podOnlyMass(stack) > 0f) {
            return Optional.of(Component.translatable(
                            "deepcharter.ore.tooltip.pod_mass",
                            OreEncumbrance.shown(OreEncumbrance.tenths(OreEncumbrance.podMassOf(stack))))
                    .withStyle(ChatFormatting.GRAY));
        }
        if (OreRegistry.typeOf(stack).isEmpty() && CargoWeight.of(stack) <= 0f) {
            return Optional.empty();
        }
        return Optional.of(Component.translatable(
                        "deepcharter.ore.tooltip.mass",
                        OreEncumbrance.shown(OreEncumbrance.tenths(OreEncumbrance.massOf(stack))))
                .withStyle(ChatFormatting.GRAY));
    }
}
