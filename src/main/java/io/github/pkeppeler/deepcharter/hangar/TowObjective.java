package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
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
        Optional<PodEntity> ownTug =
                hangar.flatMap(data -> data.tugOf(player.getUUID())).flatMap(tug -> Hangar.podOf(server, tug.pod()));
        Optional<PodEntity> tower =
                job.wreck().flatMap(id -> Hangar.podOf(server, id)).flatMap(PodTowing::tower);
        if (tower.isPresent()) {
            if (riding.equals(tower)) {
                return line(hangarPlace(server), "climb", key("key.jump"));
            }
            return riding.isEmpty() && ownTug.equals(tower)
                    ? line(at(tower.get()), "board", key("key.use"))
                    : Optional.empty();
        }
        boolean carrying = player.getInventory().contains(stack -> stack.is(PodRegistry.TOW_CABLE));
        if (riding.isPresent()) {
            PodEntity tug = riding.get();
            boolean mine = tug.chassis().isTug()
                    && PodComponents.registration(tug)
                            .filter(registration -> registration.owner().equals(charter.id()))
                            .isPresent();
            // A pilot fetching a wreck of their own has the line for that, outside the job's shaft.
            boolean fetching = hangar.flatMap(data -> data.slotOf(player.getUUID()))
                    .filter(HangarData.Slot::wrecked)
                    .isPresent();
            if (!mine || tug.stranded() || (fetching && !TowJob.isDownShaft(site, tug))) {
                return Optional.empty();
            }
            boolean landed = TowJob.isDownShaft(site, tug)
                    && tug.onGround()
                    && tug.getY() <= site.floor().getY() + 0.5;
            if (!landed) {
                return line(Optional.of(global(site, site.mouth().above())), "dive", key("key.jump"));
            }
            return carrying
                    ? line(Optional.empty(), "get_out", key("key.sneak"))
                    : line(Optional.empty(), "take_cable", key("key.inventory"));
        }
        // Above ground a cable in the pack changes nothing: it hooks nothing there.
        if (carrying && TowJob.isDownShaft(site, player)) {
            return line(ownTug.flatMap(TowObjective::at), "hook", key("key.use"));
        }
        // A player whose own Mole is wrecked keeps the line for it, until they are down the job's shaft with a tug.
        boolean wrecked = hangar.flatMap(data -> data.slotOf(player.getUUID()))
                .filter(HangarData.Slot::wrecked)
                .isPresent();
        if (ownTug.isPresent()) {
            PodEntity tug = ownTug.get();
            if (wrecked && !TowJob.isDownShaft(site, tug)) {
                return Optional.empty();
            }
            return TowJob.isDownShaft(site, tug)
                    ? line(at(tug), "sneak_cable", key("key.sneak"), key("key.use"))
                    : line(at(tug), "dive", key("key.jump"));
        }
        return !wrecked && job.taker().filter(player.getUUID()::equals).isPresent()
                ? line(hangarPlace(server), "get_tug")
                : Optional.empty();
    }

    // The fuse the job earned: to be had at the hangar, then to go in the breaker.
    private static Optional<TowObjective> fuse(
            MinecraftServer server, ServerPlayer player, Optional<TowJobData.Job> job) {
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
