package io.github.pkeppeler.deepcharter.client.ore;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.ore.OreLoad;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreTuning;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;

/**
 * The tooltip of the Ore/Fuel status (#1952), in the inventory's effect list and the catalogue's row of effects: what
 * the player carries, by how much it slows them, what counts and how to be rid of it. It replaces the time left, which
 * for this endless status is only a "∞".
 */
public final class OreLoadTooltip {
    private OreLoadTooltip() {}

    /**
     * The lines for {@code effect}, under its {@code name} as the list words it; empty for any other effect, and while
     * the player's load has not reached the client.
     */
    public static Optional<List<Component>> lines(MobEffectInstance effect, Component name, Player player) {
        if (!effect.is(OreRegistry.OVERBURDENED)) {
            return Optional.empty();
        }
        return Versioned.readable(player, OreLoad.SHOWN)
                .filter(load -> !load.equals(OreLoad.NONE))
                .map(load -> lines(name, load));
    }

    private static List<Component> lines(Component name, OreLoad load) {
        long percent = Math.round(OreTuning.DEFAULT.slowdown(load.mass()) * 100);
        List<Component> lines = new ArrayList<>();
        lines.add(name);
        lines.add(Component.translatable(
                "effect.deepcharter.overburdened.load",
                OreEncumbrance.shown(load.packTenths() + load.extraTenths()),
                percent));
        lines.add(
                Component.translatable("effect.deepcharter.overburdened.counts").withStyle(ChatFormatting.GRAY));
        if (load.extraTenths() > 0) {
            lines.add(Component.translatable(
                            "effect.deepcharter.overburdened.grip", OreEncumbrance.shown(load.extraTenths()))
                    .withStyle(ChatFormatting.GRAY));
        }
        if (load.packTenths() > 0) {
            lines.add(Component.translatable("effect.deepcharter.overburdened.fix")
                    .withStyle(ChatFormatting.GRAY));
        }
        return lines;
    }
}
