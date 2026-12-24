package io.github.pkeppeler.deepcharter.playlog;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The {@code session} lines: one for each time a player was in the world, written as they leave or the server stops.
 * A stay is saved with the world while it runs, so one that a crash cut short is written when its player next joins.
 */
final class Sessions {
    private Sessions() {}

    static void join(MinecraftServer server, ServerPlayer player) {
        PlayLog.state(server).ifPresent(state -> {
            UUID id = player.getUUID();
            PlayLog.number(server, state, id);
            PlayLogData.Person person = person(state, id);
            write(server, state, person);
            Money money = money(server, id);
            keep(server, state, person.came(PlayLog.playTime(player), money.account(), money.debt()));
        });
    }

    static void leave(MinecraftServer server, ServerPlayer player) {
        PlayLog.state(server).ifPresent(state -> {
            look(server, state, player);
            PlayLogData.Person person = person(state, player.getUUID());
            write(server, state, person);
            keep(server, state, person.gone());
            // Saved now, so that a crash after this does not write the line again.
            var _ = server.getDataStorage().scheduleSave();
        });
    }

    /** Moves the stay of {@code player} on to now. */
    static void look(MinecraftServer server, PlayLogData.State state, ServerPlayer player) {
        PlayLogData.Person person = state.people.get(player.getUUID());
        if (person == null || person.since().isEmpty()) {
            return;
        }
        PlayLogData.Reach reach = person.reach();
        if (player.gameMode.isSurvival()) {
            reach = Dives.deeper(reach, player);
        }
        Optional<PlayLogData.Build> pod = person.pod();
        if (player.getVehicle() instanceof PodEntity ridden
                && ridden.getControllingPassenger() == player
                && !ridden.chassis().isTug()
                && !Wrecks.isWreck(ridden)) {
            pod = Optional.of(Dives.build(ridden));
        }
        Money money = money(server, player.getUUID());
        keep(server, state, person.looked(PlayLog.playTime(player), money.account(), money.debt(), reach, pod));
    }

    /** The log has just written of {@code player}: {@code at} is their play time when it happened. */
    static void did(MinecraftServer server, PlayLogData.State state, UUID player, PlayLogData.Thing thing, long at) {
        keep(server, state, person(state, player).did(thing, at));
    }

    private static PlayLogData.Person person(PlayLogData.State state, UUID player) {
        return state.people.getOrDefault(player, PlayLogData.Person.unknown(player));
    }

    private static void keep(MinecraftServer server, PlayLogData.State state, PlayLogData.Person person) {
        state.people.put(person.player(), person);
        PlayLogData.get(server).changed();
    }

    /** What the player's charter has and owes: nothing and nothing outside one. */
    private record Money(long account, long debt) {}

    private static Money money(MinecraftServer server, UUID player) {
        return Charters.readableCharterOf(server, player)
                .map(charter -> new Money(charter.account(), charter.debt()))
                .orElse(new Money(0, 0));
    }

    /** Writes the line of the stay of {@code person}, when one is running. */
    private static void write(MinecraftServer server, PlayLogData.State state, PlayLogData.Person person) {
        if (person.since().isEmpty()) {
            return;
        }
        PlayLogData.Build pod = person.pod().orElse(new PlayLogData.Build("", Map.of()));
        Line line = new Line.Session(
                PlayLog.number(server, state, person.player()),
                PlayLog.minutesOf(person.since().get()),
                PlayLog.minutesOf(person.seen()),
                person.reach().layer(),
                person.reach().zone(),
                person.account(),
                person.debt(),
                pod.chassis(),
                pod.parts(),
                person.last().map(last -> PlayLogData.word(last.thing())).orElse("none"),
                person.last().map(last -> PlayLog.minutesOf(Math.max(0, person.seen() - last.at()))));
        PlayLog.write(line);
    }
}
