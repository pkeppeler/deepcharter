package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/**
 * The one line on screen that names the next thing a player can do (ADR 0208). It is worked out from the state the
 * player is in, not from a list of what was announced, so it cannot name a step already done: the first open step the
 * player can act on, reworded where the state asks for something first (a fuse in hand, a seat, ore to sell, money to
 * spend). Each control it needs is named in it with the key the player has bound.
 *
 * @param text   the line
 * @param target where it is done, in the overworld; empty when it has no one place, or the player is not there
 */
public record ObjectiveLine(Component text, Optional<BlockPos> target) {
    private static final String KEY = "deepcharter.objective.";

    /** How far the tank and hull may be down before the line stops naming them: below this share it does. */
    private static final float REFUEL_BELOW = 0.5f;

    /**
     * The line for {@code player}, or empty when nothing is left to name, or the saved state cannot be read. Never
     * throws: it runs on a tick.
     */
    public static Optional<ObjectiveLine> of(MinecraftServer server, ServerPlayer player) {
        if (!Charters.isReadable(server)
                || HandbookProgress.readableData(server).isEmpty()) {
            return Optional.empty();
        }
        List<List<HandbookChapter.Entry>> chapters = new ArrayList<>();
        for (Holder.Reference<HandbookChapter> chapter : HandbookChapters.all(server)) {
            chapters.add(chapter.value().directives());
        }
        Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
        if (charter.isEmpty()) {
            return chapters.stream()
                    .flatMap(List::stream)
                    .filter(entry -> entry.id().equals(HandbookProgress.JOIN_CHARTER))
                    .findFirst()
                    .map(entry -> named(server, player, entry));
        }
        Set<Identifier> done = HandbookProgress.completedFor(server, player.getUUID());
        List<HandbookVisibility> visibility = HandbookVisibility.of(
                chapters.stream()
                        .map(chapter ->
                                chapter.stream().map(HandbookChapter.Entry::id).toList())
                        .toList(),
                done);
        for (int index = 0; index < chapters.size(); index++) {
            if (visibility.get(index) == HandbookVisibility.CLASSIFIED) {
                break;
            }
            for (HandbookChapter.Entry entry : chapters.get(index)) {
                if (!done.contains(entry.id()) && applies(server, player, entry.id())) {
                    return Optional.of(line(server, player, charter.get(), entry, done));
                }
            }
        }
        return Optional.empty();
    }

    /** Whether there is anything to do for this open step now: a full tank is not filled, a whole hull not mended. */
    private static boolean applies(MinecraftServer server, ServerPlayer player, Identifier step) {
        String name = name(step);
        if (!name.equals("fuel_is_life.refuel_mole") && !name.equals("staying_safe.repair_hull")) {
            return true;
        }
        Optional<PodEntity> pod = riding(player).or(() -> mole(server, player));
        if (pod.isEmpty()) {
            return false;
        }
        return name.equals("fuel_is_life.refuel_mole")
                ? pod.get().fuel() < REFUEL_BELOW * PodTuning.DEFAULT.shell().fullFuel()
                : pod.get().hull() < pod.get().maxHull();
    }

    private static ObjectiveLine line(
            MinecraftServer server,
            ServerPlayer player,
            Charter charter,
            HandbookChapter.Entry entry,
            Set<Identifier> done) {
        String name = name(entry.id());
        Optional<PodEntity> riding = riding(player);
        Optional<PodEntity> mole = mole(server, player);
        boolean underground = player.level().dimension() != Level.OVERWORLD;
        if (name.equals("back_online.power_town")
                && !player.getInventory().contains(stack -> stack.is(TownFuse.ITEM))) {
            return at(server, player, key("fuse.take", use()), Optional.of(ObjectivePlace.FUSE_RACK));
        }
        if (done.contains(HandbookTriggers.BOARD_MOLE)) {
            if (riding.isEmpty() && mole.filter(Wrecks::isWreck).isPresent()) {
                return at(server, player, key("mole.wrecked"), Optional.of(ObjectivePlace.HANGAR));
            }
        }
        boolean needsSeat = entry.aboard() || name.equals("meet_the_mole.board_mole");
        if (needsSeat && riding.isEmpty()) {
            return toMole(server, player);
        }
        // A rider who does not drive her is asked nothing of the controls they do not have.
        if (entry.aboard()
                && riding.filter(pod -> pod.getControllingPassenger() != player).isPresent()) {
            return new ObjectiveLine(key("ride_along"), Optional.empty());
        }
        if (name.equals("every_sale_counts.sell_ore") && !hasOre(player, mole)) {
            return dig(server, player);
        }
        if (name.equals("every_sale_counts.buy_component")) {
            long price = UpgradeTuning.DEFAULT.price(ComponentTrack.SCANNER, 1);
            if (charter.account() < price) {
                return hasOre(player, mole)
                        ? at(
                                server,
                                player,
                                Component.translatable("deepcharter.objective.sell_more", Money.format(price)),
                                Optional.of(ObjectivePlace.ORE_PROCESSOR))
                        : dig(server, player);
            }
        }
        // Underground the arrow would point through rock at a town far overhead: the words say up.
        Optional<ObjectivePlace> place = underground ? Optional.empty() : entry.place();
        return at(server, player, key(name, keys(name)), place);
    }

    /** What a player with nothing to sell does: get to a Mole, and drill. */
    private static ObjectiveLine dig(MinecraftServer server, ServerPlayer player) {
        if (riding(player).isPresent()) {
            return at(server, player, key("fuel_is_life.drill_down", sprint()), Optional.of(ObjectivePlace.DIG_YARD));
        }
        return toMole(server, player);
    }

    /** On foot with a step done from a seat: to their Mole, or to the hangar for one. */
    private static ObjectiveLine toMole(MinecraftServer server, ServerPlayer player) {
        boolean none = HangarData.readable(server)
                .filter(data -> data.slotOf(player.getUUID()).isEmpty())
                .isPresent();
        return none
                ? at(server, player, key("mole.get"), Optional.of(ObjectivePlace.HANGAR))
                : at(server, player, key("mole.board", use()), Optional.of(ObjectivePlace.MOLE));
    }

    private static ObjectiveLine named(MinecraftServer server, ServerPlayer player, HandbookChapter.Entry entry) {
        String name = name(entry.id());
        return at(server, player, key(name, keys(name)), entry.place());
    }

    private static ObjectiveLine at(
            MinecraftServer server, ServerPlayer player, Component text, Optional<ObjectivePlace> place) {
        Optional<BlockPos> target = player.level().dimension() == Level.OVERWORLD
                ? place.flatMap(found -> position(server, player, found))
                : Optional.empty();
        return new ObjectiveLine(text, target);
    }

    private static Optional<BlockPos> position(MinecraftServer server, ServerPlayer player, ObjectivePlace place) {
        return switch (place) {
            case CONTRACT_TERMINAL -> Colony.anchor(server, ColonyAnchor.CONTRACT_TERMINAL);
            case FUSE_RACK -> TownLights.fuseRack(server);
            case BREAKER -> TownLights.breaker(server);
            case MOLE ->
                mole(server, player).map(PodEntity::blockPosition).or(() -> Colony.anchor(server, ColonyAnchor.HANGAR));
            case DIG_YARD ->
                Colony.placed(server)
                        .flatMap(colony -> ObjectiveLines.digYard(server).map(yard -> yard.middle(colony.center())));
            case TOWN -> Colony.placed(server).map(ColonySite.Placed::center);
            case ORE_PROCESSOR -> Colony.anchor(server, ColonyAnchor.ORE_PROCESSOR);
            case UPGRADE_TERMINAL -> Colony.anchor(server, ColonyAnchor.UPGRADE_TERMINAL);
            case FUEL_PUMP -> Colony.anchor(server, ColonyAnchor.FUEL_PUMP);
            case REPAIR_STATION -> Colony.anchor(server, ColonyAnchor.REPAIR_STATION);
            case HANGAR -> Colony.anchor(server, ColonyAnchor.HANGAR);
        };
    }

    private static Optional<PodEntity> riding(ServerPlayer player) {
        return player.getVehicle() instanceof PodEntity pod ? Optional.of(pod) : Optional.empty();
    }

    /** The player's Mole, when it is loaded. */
    private static Optional<PodEntity> mole(MinecraftServer server, ServerPlayer player) {
        return HangarData.readable(server)
                .flatMap(data -> data.slotOf(player.getUUID()))
                .flatMap(slot -> Hangar.podOf(server, slot.pod()));
    }

    private static boolean hasOre(ServerPlayer player, Optional<PodEntity> mole) {
        boolean packed = player.getInventory()
                .contains(stack -> OreRegistry.typeOf(stack).isPresent());
        return packed
                || riding(player)
                        .or(() -> mole)
                        .filter(pod -> !pod.cargo().entries().isEmpty())
                        .isPresent();
    }

    /** The step's path under {@code handbook/}, dots for slashes: the end of its lang key. */
    private static String name(Identifier step) {
        return step.getPath().replaceFirst("^handbook/", "").replace('/', '.');
    }

    private static Component key(String name, Object... args) {
        return Component.translatable(KEY + name, args);
    }

    /** The keys the line of the step {@code name} names, in the order of its {@code %s}. */
    private static Object[] keys(String name) {
        return switch (name) {
            case "welcome.join_charter",
                    "every_sale_counts.sell_ore",
                    "every_sale_counts.buy_component",
                    "fuel_is_life.refuel_mole",
                    "back_online.power_town",
                    "meet_the_mole.board_mole",
                    "company_property.tow_prospector" -> new Object[] {use()};
            case "fuel_is_life.fly_mole", "fuel_is_life.return_to_colony" -> new Object[] {bound("key.jump")};
            case "fuel_is_life.drill_down" -> new Object[] {sprint()};
            case "seeing_below.find_ore" -> new Object[] {bound("key.deepcharter.scanner_view")};
            case "staying_safe.line_slab" -> new Object[] {bound("key.deepcharter.line_slab")};
            default -> new Object[0];
        };
    }

    private static Component use() {
        return bound("key.use");
    }

    private static Component sprint() {
        return bound("key.sprint");
    }

    /** The key bound to {@code mapping}, read where the line is drawn, in brackets. */
    private static Component bound(String mapping) {
        return Component.literal("[").append(Component.keybind(mapping)).append("]");
    }
}
