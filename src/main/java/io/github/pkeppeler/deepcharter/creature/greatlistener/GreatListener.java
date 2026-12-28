package io.github.pkeppeler.deepcharter.creature.greatlistener;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.boss.BossRefusals;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The Great Listener (#929, CREATURES.md section 6): a Listener the size of a cathedral, hung from the roof of the
 * Singing Halls over the floor it has grown, which guards the Nervium.
 */
public final class GreatListener {
    private static final BossRefusals REFUSALS = new BossRefusals();

    private GreatListener() {}

    public static void init() {
        Lairs.init();
    }

    /** Whether the Nervium is not yet {@code taker}'s to take, which this tells them: it is not driven off for them. */
    public static boolean guards(ServerPlayer taker) {
        MinecraftServer server = taker.level().getServer();
        if (taker.isCreative()
                || Charters.readableCharterOf(server, taker.getUUID())
                        .map(Charter::id)
                        .filter(charter -> GreatListenerData.of(server, charter).isBeaten())
                        .isPresent()) {
            return false;
        }
        REFUSALS.tell(taker, Component.translatable("creature.deepcharter.great_listener_guards"));
        return true;
    }
}
