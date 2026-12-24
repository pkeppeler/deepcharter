package io.github.pkeppeler.deepcharter.playlog;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/**
 * The purchases: money an action takes from an account, held from the account's change until the action says what it
 * was. A pad's fare comes by its own event, after its countdown. Any other charge that no terminal action claims is
 * written with no player and no time.
 */
final class Purchases {
    /** Actions whose money is no purchase: a sale, and the hangar's prices of a loss, which the way back carries. */
    private static final Set<Identifier> NOT_PURCHASES = Set.of(
            OreProcessor.SELL_CARGO,
            OreProcessor.SELL_INVENTORY,
            HangarTerminal.RESTORE_WRECK,
            HangarTerminal.WRITE_OFF,
            HangarTerminal.CONFIRM_WRITE_OFF);

    /** What the action now running has taken from an account; null when it has touched none. */
    private static @Nullable Spend pending;

    /** @param part the pod part bought, when it was one */
    private record Spend(long price, long account, @Nullable String part) {}

    private Purchases() {}

    static void forget() {
        pending = null;
    }

    static void accountChanged(long delta, long account) {
        if (delta <= 0) {
            long before = pending == null ? 0 : pending.price();
            String part = pending == null ? null : pending.part();
            pending = new Spend(before - delta, account, part);
        }
    }

    static void part(ComponentTrack track, int tier) {
        if (pending != null) {
            pending = new Spend(pending.price(), pending.account(), track.id() + "_" + tier);
        }
    }

    static void acted(MinecraftServer server, TerminalType type, ServerPlayer player, Identifier action) {
        Spend spend = pending;
        pending = null;
        if (spend == null) {
            return;
        }
        if (action.equals(HangarTerminal.WRITE_OFF) || action.equals(HangarTerminal.CONFIRM_WRITE_OFF)) {
            Losses.writtenOff(server, player.getUUID());
        }
        if (NOT_PURCHASES.contains(action) || !player.gameMode.isSurvival()) {
            return;
        }
        long price = price(action, spend.price());
        if (price <= 0 && spend.part() == null) {
            return;
        }
        PlayLog.state(server).ifPresent(state -> {
            write(
                    Optional.of(PlayLog.number(server, state, player.getUUID())),
                    Optional.of(PlayLog.minutesOf(PlayLog.playTime(player))),
                    spend.part(),
                    type.id().getPath() + "/" + action.getPath(),
                    price,
                    spend.account());
            Sessions.did(server, state, player.getUUID(), PlayLogData.Thing.PURCHASE, PlayLog.playTime(player));
        });
    }

    /** A new Mole and a tug may go on the debt, which the account does not show. */
    private static long price(Identifier action, long charged) {
        if (action.equals(HangarTerminal.TAKE_MOLE)) {
            return HangarTuning.DEFAULT.newMolePrice();
        }
        if (action.equals(HangarTerminal.BUY_TUG)) {
            return HangarTuning.DEFAULT.tugPrice();
        }
        return charged;
    }

    /**
     * A pad has billed a trip, after its count and so outside any terminal action. The account shows only what it could
     * pay, so the line takes the fare itself, and nothing is left {@link #pending} for another to claim.
     */
    static void padFare(MinecraftServer server, ServerPlayer presser, CharterId charter, long fare) {
        pending = null;
        if (fare <= 0 || !presser.gameMode.isSurvival()) {
            return;
        }
        long account =
                Charters.readableFind(server, charter).map(Charter::account).orElse(0L);
        PlayLog.state(server).ifPresent(state -> {
            write(
                    Optional.of(PlayLog.number(server, state, presser.getUUID())),
                    Optional.of(PlayLog.minutesOf(PlayLog.playTime(presser))),
                    null,
                    "pad_fare",
                    fare,
                    account);
            Sessions.did(server, state, presser.getUUID(), PlayLogData.Thing.PURCHASE, PlayLog.playTime(presser));
        });
    }

    /** Writes, at the end of a tick, money taken that no terminal action claimed. */
    static void unclaimed(MinecraftServer server) {
        Spend spend = pending;
        pending = null;
        if (spend != null && spend.price() > 0) {
            write(Optional.empty(), Optional.empty(), null, "other", spend.price(), spend.account());
        }
    }

    private static void write(
            Optional<Integer> player,
            Optional<Double> minutes,
            @Nullable String part,
            String action,
            long price,
            long account) {
        PlayLog.write(new Line.Purchase(
                player, minutes, part == null ? "other" : "part", part == null ? action : part, price, account));
    }
}
