package io.github.pkeppeler.deepcharter.economy;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.start.Stage;
import io.github.pkeppeler.deepcharter.start.StageKits;
import java.util.Optional;
import net.minecraft.server.MinecraftServer;

/**
 * The money a world has at a later stage (#2345): what the balance model says its crew has there, put in by an
 * operator's command. It is here as {@link AccountCommands} is, since it is no thing with a price. It takes a stage and
 * looks the amount up in {@link StageKits}' file, so no caller can name one. Its entry is not in the registry either.
 */
public final class LaterStartMoney {
    static final String ENTRY = "operator/later_start";

    private LaterStartMoney() {}

    /** Puts on {@code charter} the account and the debt that a crew of {@code crew} has at {@code stage}. */
    public static Optional<CharterRefusal> put(MinecraftServer server, CharterId charter, Stage stage, int crew) {
        StageKits.Kit kit = StageKits.of(stage, crew);
        Optional<CharterRefusal> refused = kit.dollars() > 0
                ? Charters.deposit(
                        server, charter, new Gain.Payout(Economy.id(ENTRY), Often.NO_LIMIT, kit.dollars()).income())
                : Optional.empty();
        if (refused.isPresent() || kit.debt() == 0) {
            return refused;
        }
        return Charters.borrow(
                server,
                charter,
                new Cost.Charge(Economy.id(ENTRY), Cost.Kind.CHOICE, Often.NO_LIMIT, kit.debt()).price());
    }
}
