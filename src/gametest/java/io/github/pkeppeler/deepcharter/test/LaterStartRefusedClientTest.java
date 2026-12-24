package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.rampup.RampUpData;
import io.github.pkeppeler.deepcharter.rampup.RampUpMark;
import io.github.pkeppeler.deepcharter.start.LaterStart;
import io.github.pkeppeler.deepcharter.start.Stage;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.stats.Stats;
import net.minecraft.world.level.GameType;

/**
 * {@code /deepcharter start} in a world that is not new (#2345): each thing that says somebody has played refuses it,
 * by name and with nothing changed, and only an operator has the command.
 */
public class LaterStartRefusedClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext world =
                context.worldBuilder().setUseConsistentSettings(false).create()) {
            TestServerContext server = world.getServer();
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            server.runOnServer(LaterStartRefusedClientTest::eachSignOfPlayRefuses);
            // The last sign is the real thing: a charter in town has its Mole within a second.
            server.runOnServer(running -> {
                ServerPlayer player = running.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                require(Charters.found(running, player.getUUID(), "Early Birds").isEmpty(), "no charter was founded");
            });
            ClientWait.until(
                    context,
                    "the player's Mole",
                    () -> server.computeOnServer(
                            running -> !HangarData.get(running).state().moles().isEmpty()),
                    () -> "no Mole");
            server.runOnServer(running -> refusedAs(running, "mole"));
        }
    }

    private static void eachSignOfPlayRefuses(MinecraftServer server) {
        UUID player = server.getPlayerList().getPlayers().getFirst().getUUID();
        WorldData.with(server, TownPower.TYPE, TownPowers.on(), () -> refusedAs(server, "power"));
        RampUpData driven = new RampUpData();
        driven.put(new RampUpData.Entry(player, "somebody", true, 100, Map.of(RampUpMark.POD, 100L)));
        WorldData.with(server, RampUpData.TYPE, driven, () -> refusedAs(server, "played"));
        // Long play with no mark, by somebody who has left since: a player who walked, built and looted.
        RampUpData walked = new RampUpData();
        walked.put(new RampUpData.Entry(UUID.randomUUID(), "gone", true, 24_001, Map.of()));
        WorldData.with(server, RampUpData.TYPE, walked, () -> refusedAs(server, "long"));
        // The one who never left has no such row yet: their own statistic says it.
        ServerPlayer host = server.getPlayerList().getPlayers().getFirst();
        int played = host.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
        host.getStats().setValue(host, Stats.CUSTOM.get(Stats.PLAY_TIME), 24_001);
        refusedAs(server, "long");
        host.getStats().setValue(host, Stats.CUSTOM.get(Stats.PLAY_TIME), played);
        CharterData left = new CharterData();
        left.found(player, "Left", CharterId.random());
        left.leave(player);
        WorldData.with(server, CharterData.TYPE, left, () -> refusedAs(server, "dormant"));
        CharterData two = new CharterData();
        two.found(player, "One", CharterId.random());
        two.found(UUID.randomUUID(), "Two", CharterId.random());
        WorldData.with(server, CharterData.TYPE, two, () -> refusedAs(server, "charters"));
        CharterData paid = new CharterData();
        CharterId id = CharterId.random();
        paid.found(player, "Paid", id);
        WorldData.with(server, CharterData.TYPE, paid, () -> {
            require(TestMoney.deposit(server, id, 5).isEmpty(), "the deposit is refused");
            refusedAs(server, "played");
        });
        server.getCommands()
                .performPrefixedCommand(
                        server.createCommandSourceStack().withPermission(PermissionSet.NO_PERMISSIONS),
                        "deepcharter start layer_2");
        require(!LaterStart.began(server), "a player who is no operator started the world late");
    }

    private static void refusedAs(MinecraftServer server, String reason) {
        for (Stage stage : Stage.values()) {
            Optional<String> key =
                    LaterStart.begin(server, stage).map(line -> ((TranslatableContents) line.getContents()).getKey());
            require(
                    key.equals(Optional.of("deepcharter.start.refusal." + reason)),
                    "started at " + stage + " it should refuse as " + reason + ", and says " + key);
        }
        require(!LaterStart.began(server), "a refused world is marked as started");
    }
}
