package io.github.pkeppeler.deepcharter.pad;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.outpost.OutpostAccess;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.terminal.TerminalActions;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeatures;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** The pads' buttons: a trip from the fuel pump or the Hoist House, and a plate sold at the Hoist House. */
public final class PadTerminals {
    /** Goes by pad: home from an outpost, or out to the plate named by {@link #LAYER_KEY} and {@link #OWNER_KEY}. */
    public static final Identifier SEND = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pad_send");
    /** Buys one pad plate. */
    public static final Identifier BUY_PLATE = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "buy_pad_plate");

    public static final String LAYER_KEY = "layer";
    /** The fare the button showed, a long: a press at any other is refused. */
    public static final String FARE_KEY = "fare";
    /** The owner charter's UUID, as a string. */
    public static final String OWNER_KEY = "owner";

    /** The trip, whose page names who carries what. */
    private static final TerminalAction SENDING = new TerminalAction() {
        @Override
        public Optional<Component> run(Context context) {
            return send(context);
        }

        @Override
        public Component pageLine(ServerPlayer player, Component refusal) {
            return PadTravel.pageLine(player, refusal);
        }
    };

    private PadTerminals() {}

    static void init() {
        TerminalActions.register(TerminalTypes.FUEL_PUMP, SEND, OutpostAccess.guarded(SENDING));
        TerminalActions.register(PadRegistry.HOIST_HOUSE, SEND, SENDING);
        TerminalActions.register(PadRegistry.HOIST_HOUSE, BUY_PLATE, PadTerminals::buyPlate);
        TerminalFeatures.register(TerminalTypes.FUEL_PUMP, PadView.STREAM_CODEC, PadTravel::view);
        TerminalFeatures.register(PadRegistry.HOIST_HOUSE, PadView.STREAM_CODEC, PadTravel::view);
        // money: screen.deepcharter.hoist_house.about.plate
        TerminalWares.register(
                PadRegistry.HOIST_HOUSE,
                BUY_PLATE,
                BUY_PLATE.getPath(),
                "screen.deepcharter.hoist_house.about.plate",
                Money.format(PadPrices.plate()));
    }

    private static Optional<Component> send(TerminalAction.Context context) {
        CompoundTag args = context.args();
        UUID owner = args.getString(OWNER_KEY).flatMap(PadTerminals::parse).orElse(new UUID(0, 0));
        OptionalLong shown = args.getLong(FARE_KEY).map(OptionalLong::of).orElseGet(OptionalLong::empty);
        return PadTravel.send(
                context.player(), context.charter(), context.pos(), args.getIntOr(LAYER_KEY, 0), owner, shown);
    }

    private static Optional<Component> buyPlate(TerminalAction.Context context) {
        Optional<Charter> charter = context.charter();
        if (charter.isEmpty()) {
            return Optional.of(CharterRefusal.NOT_ON_A_CHARTER.message());
        }
        Optional<String> why = PadDesk.refusal(context.server(), context.player(), charter.get());
        if (why.isPresent()) {
            return Optional.of(Component.translatable("message.deepcharter.pad.desk." + why.get()));
        }
        Optional<CharterRefusal> refused =
                Charters.spend(context.server(), charter.get().id(), PadPrices.PLATE.price());
        if (refused.isPresent()) {
            return Optional.of(refused.get().message());
        }
        context.player().getInventory().add(new ItemStack(PadRegistry.PLATE_ITEM));
        Terminals.say(context.player(), Terminals.packed(context.player(), PadRegistry.PLATE_ITEM));
        return Optional.empty();
    }

    private static Optional<UUID> parse(String text) {
        try {
            return Optional.of(UUID.fromString(text));
        } catch (IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }
}
