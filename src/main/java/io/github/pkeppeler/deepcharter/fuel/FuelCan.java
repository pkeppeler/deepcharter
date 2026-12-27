package io.github.pkeppeler.deepcharter.fuel;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.outpost.OutpostAccess;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.terminal.TerminalActions;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * The fuel can (#2275, ADR 0226): {@link #FILL} fills one in the player's pack at a fuel pump, at the pump's own price
 * a litre, and using it on a pod pours in what the tank has room for. The rest stays in the can, and the can is kept.
 * Anyone may pour into any pod, as with coal ({@code PodFuel}).
 *
 * <p>It holds pump fuel, which leaves no soot. It is not in the {@code pod_fuel} tag and goes in no fuel slot: the slot
 * feeds the tank by itself, tick after tick, and a can empties only by a player's own act.
 *
 * <p>A can is empty until filled ({@link FuelLitres}); the Haul Road's hauler gives a {@link #full} one (#2200).
 */
public final class FuelCan {
    public static final Identifier FILL = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "fill_can");

    /** Less than this many litres, in a can or as room in a can or a tank, counts as none. */
    private static final float NOTHING = 0.05f;

    private FuelCan() {}

    static void init() {
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                entity instanceof PodEntity pod ? pour(player, hand, pod) : InteractionResult.PASS);
        TerminalActions.register(TerminalTypes.FUEL_PUMP, FILL, OutpostAccess.guarded(FuelCan::fill));
        TerminalWares.register(
                TerminalTypes.FUEL_PUMP,
                FILL,
                FuelPump.ware(FILL),
                "screen.deepcharter.fuel_pump.about.fill_can",
                FuelTuning.DEFAULT.can().shownLitres());
    }

    /** A new can, filled to the brim. */
    public static ItemStack full() {
        ItemStack can = new ItemStack(FuelRegistry.FUEL_CAN);
        topUp(can);
        return can;
    }

    /** False for a can whose litres another version saved: nothing here pours it, fills it or writes over it. */
    private static boolean isReadable(ItemStack can) {
        return !(can.get(FuelRegistry.FUEL_LITRES) instanceof Versioned.Unreadable<FuelLitres>);
    }

    /** The litres in {@code stack}: 0 for an empty can, an unreadable one and anything that is no can. */
    public static float litres(ItemStack stack) {
        return stack.get(FuelRegistry.FUEL_LITRES) instanceof Versioned.Readable<FuelLitres> readable
                ? readable.value().litres()
                : 0f;
    }

    /** The litres {@code can} has room for; 0 for an unreadable one and anything that is no can. */
    public static float room(ItemStack can) {
        if (!can.is(FuelRegistry.FUEL_CAN) || !isReadable(can)) {
            return 0f;
        }
        float room = FuelTuning.DEFAULT.can().litres() - litres(can);
        return room < NOTHING ? 0f : room;
    }

    /** The mass of a can and the fuel in it; 0 for anything that is no can. */
    public static float mass(ItemStack stack) {
        FuelTuning.Can can = FuelTuning.DEFAULT.can();
        return stack.is(FuelRegistry.FUEL_CAN) ? can.emptyMass() + litres(stack) * can.massPerLitre() : 0f;
    }

    /** Why no can {@code player} carries takes fuel, for one who carries a can: each is full, or not to be read. */
    public static Component whyNotFilled(Player player) {
        boolean full = player.getInventory().contains(stack -> litres(stack) > 0f);
        return Component.translatable(
                full ? "message.deepcharter.fuel.can_full" : "message.deepcharter.fuel.can_unreadable");
    }

    /** Whether {@code player} carries a can with fuel in it. */
    public static boolean carriesFuel(Player player) {
        return player.getInventory().contains(stack -> litres(stack) > 0f);
    }

    /** Whether {@code player} carries a can, empty or not. */
    public static boolean carriesOne(Player player) {
        return player.getInventory().contains(stack -> stack.is(FuelRegistry.FUEL_CAN));
    }

    /** Whether {@code player} carries a can whose litres this version reads, empty or not. */
    public static boolean carriesReadableOne(Player player) {
        return player.getInventory().contains(stack -> stack.is(FuelRegistry.FUEL_CAN) && isReadable(stack));
    }

    /** The can {@link #FILL} fills: the one in hand when it has room, else the first in the pack that has. */
    public static Optional<ItemStack> toFill(Player player) {
        ItemStack held = player.getMainHandItem();
        if (room(held) > 0f) {
            return Optional.of(held);
        }
        Inventory pack = player.getInventory();
        for (int slot = 0; slot < pack.getContainerSize(); slot++) {
            ItemStack stack = pack.getItem(slot);
            if (room(stack) > 0f) {
                return Optional.of(stack);
            }
        }
        return Optional.empty();
    }

    /** Fills {@code can} to the brim, for one who gives the fuel away. */
    public static void topUp(ItemStack can) {
        setLitres(can, FuelTuning.DEFAULT.can().litres());
    }

    /** The can's tooltip lines, or none for anything else. */
    public static List<Component> tooltip(ItemStack stack) {
        if (!stack.is(FuelRegistry.FUEL_CAN)) {
            return List.of();
        }
        Component holds = isReadable(stack)
                ? Component.translatable(
                        "deepcharter.fuel.can.tooltip",
                        shown(litres(stack)),
                        FuelTuning.DEFAULT.can().shownLitres())
                : Component.translatable("message.deepcharter.fuel.can_unreadable");
        return List.of(
                holds.copy().withStyle(ChatFormatting.GRAY),
                Component.translatable("deepcharter.fuel.can.heavy").withStyle(ChatFormatting.GRAY));
    }

    private static void setLitres(ItemStack can, float litres) {
        if (litres < NOTHING) {
            can.remove(FuelRegistry.FUEL_LITRES);
        } else {
            can.set(
                    FuelRegistry.FUEL_LITRES,
                    Versioned.of(new FuelLitres(
                            Math.min(litres, FuelTuning.DEFAULT.can().litres()))));
        }
    }

    private static String shown(float litres) {
        return String.format(Locale.ROOT, "%.1f", litres);
    }

    private static InteractionResult pour(Player player, InteractionHand hand, PodEntity pod) {
        ItemStack can = player.getItemInHand(hand);
        // A wreck burns nothing, and a click on one salvages it (Wrecks), whatever is in the hand.
        if (!can.is(FuelRegistry.FUEL_CAN) || player.isSpectator() || Wrecks.isWreck(pod)) {
            return InteractionResult.PASS;
        }
        float held = litres(can);
        if (held <= 0f) {
            // An empty can pours nothing, and its player boards with it in hand as with any other item. In chat, since
            // boarding puts vanilla's own line on the action bar.
            if (pod.stranded() && player instanceof ServerPlayer serverPlayer) {
                serverPlayer.sendSystemMessage(Component.translatable(
                        isReadable(can)
                                ? "message.deepcharter.fuel.can_empty"
                                : "message.deepcharter.fuel.can_unreadable"));
            }
            return InteractionResult.PASS;
        }
        if (player.getVehicle() instanceof PodEntity) {
            // The client answers SUCCESS so that the click reaches the server, which refuses it and says why.
            return useSeated(player, can) && !pod.level().isClientSide()
                    ? InteractionResult.FAIL
                    : InteractionResult.SUCCESS;
        }
        // The pod's fuel and its parts are synced, so both sides answer the same.
        float tank = PodStats.of(pod).tankLitres();
        float room = tank - FuelPump.litres(pod);
        if (room < NOTHING) {
            return InteractionResult.PASS;
        }
        if (pod.level().isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        float full = PodTuning.DEFAULT.shell().fullFuel();
        float poured = Math.min(held, room);
        PodFuel.fillTo(pod, poured == room ? full : pod.fuel() + poured / tank * full);
        float left = player.hasInfiniteMaterials() ? held : held - poured;
        setLitres(can, left);
        pod.level().playSound(null, pod.blockPosition(), DeepSound.FUEL_REFUEL.event(), SoundSource.BLOCKS, 1f, 1f);
        say(
                player,
                litres(can) > 0f
                        ? Component.translatable("message.deepcharter.fuel.can_poured", shown(poured), shown(left))
                        : Component.translatable("message.deepcharter.fuel.can_poured_last", shown(poured)));
        return InteractionResult.SUCCESS;
    }

    /** Tells a player who uses a can with fuel in it from a pod's seat to get out first; false anywhere else. */
    static boolean useSeated(Player player, ItemStack can) {
        if (!(player.getVehicle() instanceof PodEntity) || litres(can) <= 0f) {
            return false;
        }
        say(player, Component.translatable("message.deepcharter.fuel.can_seated", Component.keybind("key.sneak")));
        return true;
    }

    private static void say(Player player, Component line) {
        if (player instanceof ServerPlayer serverPlayer) {
            // action-bar: message.deepcharter.fuel.can_poured message.deepcharter.fuel.can_poured_last
            // action-bar: message.deepcharter.fuel.can_seated
            serverPlayer.sendOverlayMessage(line);
        }
    }

    /** As {@link FuelPump#FILL}: whole litres, the last one charged whole, and as many as the account pays for. */
    private static Optional<Component> fill(TerminalAction.Context context) {
        Optional<CharterId> charter = context.charter().map(found -> found.id());
        if (charter.isEmpty()) {
            return Optional.of(CharterRefusal.NOT_ON_A_CHARTER.message());
        }
        ServerPlayer player = context.player();
        Optional<ItemStack> can = toFill(player);
        if (can.isEmpty()) {
            return Optional.of(
                    carriesOne(player)
                            ? whyNotFilled(player)
                            : Component.translatable("message.deepcharter.fuel.no_can"));
        }
        float room = room(can.get());
        Level level = player.level();
        int y = context.pos().getY();
        long price = OutpostRates.fuelPricePerLitre(level, y);
        long affordable = Charters.findOrThrow(context.server(), charter.get())
                        .orElseThrow()
                        .account()
                / price;
        if (affordable < 1) {
            return Optional.of(Component.translatable("message.deepcharter.fuel.cannot_pay", Money.format(price)));
        }
        long wanted = (long) Math.ceil(room - NOTHING);
        int sold = (int) Math.min(wanted, affordable);
        Optional<CharterRefusal> refusal = Charters.spend(
                context.server(), charter.get(), FuelPrices.LITRE.price(sold, OutpostRates.fuelFactor(level, y)));
        if (refusal.isPresent()) {
            return Optional.of(refusal.get().message());
        }
        setLitres(can.get(), litres(can.get()) + Math.min(sold, room));
        level.playSound(null, context.pos(), DeepSound.FUEL_REFUEL.event(), SoundSource.BLOCKS, 1f, 1f);
        // Said for every fill: with a second can that has room the button stays FILL CAN.
        Terminals.say(
                player,
                Component.translatable(
                        sold < wanted
                                ? "message.deepcharter.fuel.can_filled_short"
                                : "message.deepcharter.fuel.can_filled",
                        shown(litres(can.get())),
                        FuelTuning.DEFAULT.can().shownLitres()));
        return Optional.empty();
    }
}
