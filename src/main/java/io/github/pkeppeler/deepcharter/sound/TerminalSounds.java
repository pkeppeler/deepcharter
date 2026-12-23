package io.github.pkeppeler.deepcharter.sound;

import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.repair.RepairStation;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTerminal;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;

/**
 * The sound of a terminal button, played to the player who pressed it and to no one else: the sale and purchase sounds of the
 * actions below, and the error sound of every refusal. An action not listed here makes no sound of its own: a new
 * Mole sounds as a purchase only when it cost money, which {@code HangarTerminal} plays itself.
 *
 * <p>A pod that comes to rest with terminals in reach plays the confirm tone to everyone seated in it
 * ({@link TerminalEvents#IN_REACH}, #1880).
 *
 * <p>The fuse going in is heard at the breaker: the power-on and a rising chord, played in the world where the player
 * stands. The chord's file opens on as much quiet as the power-on's click and hum-up, so the two start together and the
 * chord follows. No chapter phrase plays over the chord ({@link HymnMoments#holdPhrasesFor}). The slam and the lamps
 * are {@code colony/TownLights}'s.
 */
public final class TerminalSounds {
    private static final Map<Identifier, DeepSound> ACTIONS = Map.ofEntries(
            Map.entry(OreProcessor.SELL_CARGO, DeepSound.UI_SALE),
            Map.entry(OreProcessor.SELL_INVENTORY, DeepSound.UI_SALE),
            Map.entry(OreProcessor.FUSE_SPOIL, DeepSound.UI_PURCHASE),
            Map.entry(OreProcessor.PRESS_CRATES, DeepSound.UI_PURCHASE),
            Map.entry(FuelPump.BUY, DeepSound.UI_PURCHASE),
            Map.entry(FuelPump.FILL, DeepSound.UI_PURCHASE),
            Map.entry(UpgradeTerminal.BUY, DeepSound.UI_PURCHASE),
            Map.entry(RepairStation.BUY, DeepSound.UI_PURCHASE),
            Map.entry(HangarTerminal.RESTORE_WRECK, DeepSound.UI_PURCHASE),
            Map.entry(HangarTerminal.SCRAP_WRECK, DeepSound.UI_PURCHASE),
            Map.entry(HangarTerminal.WRITE_OFF, DeepSound.UI_PURCHASE),
            Map.entry(HangarTerminal.CONFIRM_WRITE_OFF, DeepSound.UI_PURCHASE));

    private TerminalSounds() {}

    static void init() {
        TerminalEvents.ACTED.register((server, type, player, action) -> {
            DeepSound sound = ACTIONS.get(action);
            if (sound != null) {
                SoundPackets.playTo(player, sound);
            }
        });
        TerminalEvents.IN_REACH.register(player -> SoundPackets.playTo(player, DeepSound.UI_CONFIRM));
        TerminalEvents.REFUSED.register((player, refusal) -> SoundPackets.playTo(player, DeepSound.UI_ERROR));
        TerminalEvents.POWERED.register((server, player) -> {
            HymnMoments.holdPhrasesFor(server, SoundTuning.DEFAULT.terminalOnlineTicks());
            for (DeepSound sound : List.of(DeepSound.TERMINAL_POWER_ON, DeepSound.TERMINAL_ONLINE)) {
                player.level()
                        .playSound(
                                null, player.getX(), player.getY(), player.getZ(), sound.event(), SoundSource.BLOCKS);
            }
        });
    }
}
