package io.github.pkeppeler.deepcharter.fuel;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.Price;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.outpost.OutpostAccess;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodCoolantTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.PodPick;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.terminal.TerminalActions;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * The fuel pump's coolant row (#1666): {@link #LOAD} fills the rack of the coolant system on the pod parked at the
 * pump with canisters, apart from its fuel (the user's decision of 2026-11-28). A part-used canister is topped up for
 * its share: the price is the quenches loaded at {@link PodCoolantTuning#canisterPrice} a canister, rounded up to the
 * dollar. When the account cannot pay for a full rack it loads as many quenches as it pays for. The price is the same
 * at every pump: coolant is not fuel, and the depth rates are fuel's.
 */
public final class CoolantPump {
    public static final Identifier LOAD = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "load_coolant");

    private CoolantPump() {}

    static void init() {
        TerminalActions.register(TerminalTypes.FUEL_PUMP, LOAD, OutpostAccess.guarded(CoolantPump::load));
        TerminalWares.register(
                TerminalTypes.FUEL_PUMP,
                LOAD,
                FuelPump.ware(LOAD),
                "screen.deepcharter.fuel_pump.about.coolant",
                PodCoolantTuning.DEFAULT.quenchesPerCanister());
    }

    /** What loading {@code quenches} costs, rounded up to the dollar. */
    public static Price price(int quenches) {
        return FuelPrices.COOLANT_CANISTER.priceOfParts(quenches, PodCoolantTuning.DEFAULT.quenchesPerCanister());
    }

    /** The quenches the pod's rack has room for: 0 with no coolant system. */
    public static int room(PodEntity pod) {
        return PodCoolant.capacity(pod) - PodCoolant.quenches(pod);
    }

    private static Optional<Component> load(TerminalAction.Context context) {
        Optional<CharterId> charter = context.charter().map(found -> found.id());
        if (charter.isEmpty()) {
            return Optional.of(CharterRefusal.NOT_ON_A_CHARTER.message());
        }
        Optional<PodEntity> parked = PodPick.served(context.player(), context.pos(), context.charter());
        if (parked.isEmpty()) {
            return Optional.of(Component.translatable("message.deepcharter.fuel.no_pod"));
        }
        PodEntity pod = parked.get();
        if (!PodCoolant.isReadable(pod)) {
            return Optional.of(Component.translatable("message.deepcharter.fuel.reserve_unreadable"));
        }
        if (PodCoolant.tier(pod) == 0) {
            return Optional.of(Component.translatable("message.deepcharter.fuel.no_coolant_system"));
        }
        int room = room(pod);
        if (room <= 0) {
            return Optional.of(Component.translatable("message.deepcharter.fuel.coolant_full"));
        }
        long account = Charters.findOrThrow(context.server(), charter.get())
                .orElseThrow()
                .account();
        int loaded = room;
        while (loaded > 0 && price(loaded).dollars() > account) {
            loaded--;
        }
        if (loaded == 0) {
            return Optional.of(
                    Component.translatable("message.deepcharter.fuel.cannot_pay", Money.format(price(1).dollars())));
        }
        Optional<CharterRefusal> refusal = Charters.spend(context.server(), charter.get(), price(loaded));
        if (refusal.isPresent()) {
            return Optional.of(refusal.get().message());
        }
        PodCoolant.setQuenches(pod, PodCoolant.quenches(pod) + loaded);
        return Optional.empty();
    }
}
