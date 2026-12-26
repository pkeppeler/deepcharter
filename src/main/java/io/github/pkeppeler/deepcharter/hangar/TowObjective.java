package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.fuel.CarriedFuel;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/**
 * What the objective line says to somebody on the first tow (#2204, ADR 0208 and 0214). The line is for the one doing
 * it: the pilot of the job's tug, whoever holds the cable, the member whose tug is out and the member who took the
 * job. A crewmate standing by is told nothing of it.
 *
 * @param text  the line; a key it names is a keybind, which the client words
 * @param where where it is done, when it has one place
 */
public record TowObjective(Component text, Optional<GlobalPos> where) {
    private static final String KEY = "deepcharter.objective.tow_job.";

    /** Blocks from a dropped wreck within which somebody on foot is at it. */
    private static final double AT_HAND = 24;

    /** Blocks from a dropped wreck within which a landed tug has arrived. */
    private static final double ALONGSIDE = 12;

    /** The line for {@code player}, or empty when the job has none for them. Never throws: it runs on a tick. */
    public static Optional<TowObjective> of(MinecraftServer server, ServerPlayer player) {
        Optional<TowJobData> data = TowJobData.readable(server);
        Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
        if (data.isEmpty() || charter.isEmpty()) {
            return Optional.empty();
        }
        Optional<TowObjective> fuse =
                fuse(server, player, data.get().of(charter.get().id()));
        Optional<TowJobData.Job> job =
                data.get().of(charter.get().id()).filter(held -> held.spot().isPresent());
        if (job.isEmpty()) {
            return fuse;
        }
        Optional<TowJobSite> site = TowJobSite.of(server, job.get().spot().orElseThrow());
        if (site.isEmpty()) {
            return fuse;
        }
        return step(server, player, charter.get(), job.get(), site.get()).or(() -> fuse);
    }

    private static Optional<TowObjective> step(
            MinecraftServer server, ServerPlayer player, Charter charter, TowJobData.Job job, TowJobSite site) {
        Optional<PodEntity> riding =
                player.getVehicle() instanceof PodEntity pod && pod.getControllingPassenger() == player
                        ? Optional.of(pod)
                        : Optional.empty();
        Optional<HangarData> hangar = HangarData.readable(server);
        Optional<HangarData.Tug> record = hangar.flatMap(data -> data.tugOf(player.getUUID()));
        Optional<PodEntity> ownTug = Hangar.usefulTug(server, player);
        Optional<PodEntity> wreck = job.wreck().flatMap(id -> Hangar.podOf(server, id));
        Optional<PodEntity> tower = wreck.flatMap(PodTowing::tower);
        if (tower.isPresent()) {
            if (riding.equals(tower)) {
                return line(
                        hangarPlace(server), Hangar.colonyHasHatch(server) ? "climb_hatch" : "climb", key("key.jump"));
            }
            if (riding.isPresent() || !ownTug.equals(tower)) {
                return Optional.empty();
            }
            return tower.get().stranded()
                    ? dryTug(player, job, tower.get(), true)
                    : line(at(tower.get()), "board", key("key.use"));
        }
        // In the bay, off its cable: the pay comes in a moment, and there is nothing left to do.
        if (wreck.filter(found -> TowJob.isHome(server, found)).isPresent()) {
            return Optional.empty();
        }
        // The wreck lies in its shaft, unless somebody dropped it on the way.
        Optional<PodEntity> dropped = wreck.filter(found -> !TowJob.isDownShaft(site, found));
        boolean atWreck =
                dropped.map(found -> near(player, found, AT_HAND)).orElseGet(() -> TowJob.isDownShaft(site, player));
        boolean carrying = player.getInventory().contains(stack -> stack.is(PodRegistry.TOW_CABLE));
        boolean wrecked = hangar.flatMap(data -> data.slotOf(player.getUUID()))
                .filter(HangarData.Slot::wrecked)
                .isPresent();
        if (riding.isPresent()) {
            PodEntity tug = riding.get();
            boolean mine = tug.chassis().isTug()
                    && PodComponents.registration(tug)
                            .filter(registration -> registration.owner().equals(charter.id()))
                            .isPresent();
            // A pilot fetching a wreck of their own has the line for that, outside the job's shaft.
            if (!mine || (wrecked && !TowJob.isDownShaft(site, tug))) {
                return Optional.empty();
            }
            boolean landed = tug.onGround()
                    && dropped.map(found -> near(tug, found, ALONGSIDE))
                            .orElseGet(() -> TowJob.isDownShaft(site, tug)
                                    && tug.getY() <= site.floor().getY() + 0.5);
            if (!landed) {
                if (dropped.isPresent()) {
                    return line(at(dropped.get()), "fly_to_wreck");
                }
                // In the shaft the mouth is behind them: only the brake is left to say.
                return TowJob.isDownShaft(site, tug)
                        ? line(Optional.empty(), "brake", key("key.jump"))
                        : line(Optional.of(global(site, site.mouth().above())), "dive", key("key.jump"));
            }
            return carrying
                    ? line(Optional.empty(), "get_out", key("key.sneak"))
                    : line(Optional.empty(), "take_cable", key("key.inventory"));
        }
        // Every tug of theirs dry: nothing flies until one is filled or bought. A wreck of their own has its own line.
        if (record.isPresent()
                && Hangar.allTugsDry(server, player)
                && !(wrecked && !TowJob.isDownShaft(site, player))) {
            return Hangar.nearestTug(server, player).flatMap(tug -> dryTug(player, job, tug, false));
        }
        // Away from the wreck a cable in the pack changes nothing: it hooks nothing there.
        if (carrying && atWreck) {
            return line(ownTug.flatMap(TowObjective::at), "hook", key("key.use"));
        }
        // A player whose own Mole is wrecked keeps the line for it, until they are down the job's shaft.
        if (wrecked && !TowJob.isDownShaft(site, player)) {
            return Optional.empty();
        }
        if (record.isPresent()) {
            // With no tug to send them to, one of theirs is out of the loaded world and may fly: no line.
            return ownTug.flatMap(tug -> onFootWithTug(player, site, dropped, atWreck, tug));
        }
        if (job.taker().filter(player.getUUID()::equals).isEmpty()) {
            return Optional.empty();
        }
        // Somebody else has the job's tug, or flies one of their own that may be bound for the wreck.
        boolean tugOut = job.freeTug()
                        .filter(tug -> hangar.filter(data -> data.isTugOut(tug)).isPresent())
                        .isPresent()
                || charter.roster().stream()
                        .flatMap(member -> hangar.stream().flatMap(data -> data.tugsOf(member).stream()))
                        .flatMap(tug -> Hangar.podOf(server, tug.pod()).stream())
                        .anyMatch(tug -> underWay(server, tug));
        return tugOut ? Optional.empty() : line(hangarPlace(server), "get_tug");
    }

    // With fuel in the pack, filling the dry tug is the cheap way on. Without, a tug that holds the wreck must be
    // fetched fuel, since another cannot take a wreck off its cable; else the HANGAR has another, free while owed.
    private static Optional<TowObjective> dryTug(
            ServerPlayer player, TowJobData.Job job, PodEntity tug, boolean towing) {
        MinecraftServer server = player.level().getServer();
        if (CarriedFuel.of(player) != CarriedFuel.NONE) {
            return line(at(tug), "fill_tug", key("key.use"));
        }
        if (towing) {
            return line(at(tug), "bring_fuel");
        }
        return line(hangarPlace(server), job.owesTug() ? "get_tug" : "new_tug");
    }

    // A tug somebody may be flying to the wreck: it has left the bay, has fuel, and is not back there standing empty.
    private static boolean underWay(MinecraftServer server, PodEntity tug) {
        return PodTug.launched(tug)
                && !tug.stranded()
                && !(Hangar.inBay(server, tug) && tug.getPassengers().isEmpty());
    }

    private static Optional<TowObjective> onFootWithTug(
            ServerPlayer player, TowJobSite site, Optional<PodEntity> dropped, boolean atWreck, PodEntity tug) {
        boolean alongside =
                dropped.map(found -> near(tug, found, ALONGSIDE)).orElseGet(() -> TowJob.isDownShaft(site, tug));
        if (!alongside) {
            return board(player, tug);
        }
        if (atWreck) {
            return line(at(tug), "sneak_cable", key("key.sneak"), key("key.use"));
        }
        return dropped.isPresent()
                ? board(player, tug)
                : line(Optional.of(global(site, site.mouth().above())), "tug_down");
    }

    // With the cable in hand a click would pick the tug for a hook: the cable goes away first.
    private static Optional<TowObjective> board(ServerPlayer player, PodEntity tug) {
        return line(at(tug), PodTowing.clickPicks(player, tug) ? "board_cable" : "board", key("key.use"));
    }

    private static boolean near(Entity from, Entity wreck, double reach) {
        return from.level() == wreck.level() && from.distanceTo(wreck) <= reach;
    }

    // The fuse the job earned: to be had at the hangar, then to go in the breaker.
    private static Optional<TowObjective> fuse(
            MinecraftServer server, ServerPlayer player, Optional<TowJobData.Job> job) {
        boolean wrecked = HangarData.readable(server)
                .flatMap(data -> data.slotOf(player.getUUID()))
                .filter(HangarData.Slot::wrecked)
                .isPresent();
        if (player.getVehicle() != null || wrecked) {
            return Optional.empty();
        }
        if (job.filter(done -> done.done()
                        && done.fuseOwed()
                        && done.taker().filter(player.getUUID()::equals).isPresent())
                .isPresent()) {
            return line(hangarPlace(server), "fuse_owed");
        }
        if (job.filter(TowJobData.Job::done).isEmpty()
                || !Buildings.stands(server, Building.PAY_OFFICE)
                || Buildings.isAwake(server, Building.PAY_OFFICE)
                || !player.getInventory().contains(stack -> stack.is(Building.PAY_OFFICE.fuse()))) {
            return Optional.empty();
        }
        Optional<GlobalPos> breaker =
                TownLights.breaker(server, Building.PAY_OFFICE).map(pos -> GlobalPos.of(Level.OVERWORLD, pos));
        return line(breaker, "fit_fuse", key("key.use"));
    }

    private static Optional<GlobalPos> hangarPlace(MinecraftServer server) {
        return Colony.anchor(server, ColonyAnchor.HANGAR).map(pos -> GlobalPos.of(Level.OVERWORLD, pos));
    }

    private static GlobalPos global(TowJobSite site, BlockPos pos) {
        return GlobalPos.of(site.level().dimension(), pos);
    }

    private static Optional<GlobalPos> at(PodEntity pod) {
        return Optional.of(GlobalPos.of(pod.level().dimension(), pod.blockPosition()));
    }

    private static Component key(String mapping) {
        return Component.keybind(mapping);
    }

    private static Optional<TowObjective> line(Optional<GlobalPos> where, String name, Object... args) {
        return Optional.of(new TowObjective(Component.translatable(KEY + name, args), where));
    }
}
