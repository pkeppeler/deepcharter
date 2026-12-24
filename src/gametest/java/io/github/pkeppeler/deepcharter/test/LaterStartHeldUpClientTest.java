package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLines;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.start.StartData;
import io.github.pkeppeler.deepcharter.start.StartData.Started;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * {@code /deepcharter start} where something is in the way (#2345): a hangar with room for the crew's Moles alone, and
 * a chest in the ground of every place a shaft could go. Each is told to the one who can do something about it, once,
 * and the pods come as soon as there is room.
 */
public class LaterStartHeldUpClientTest implements FabricClientGameTest {
    private static final int CREW = 2;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext world =
                context.worldBuilder().setUseConsistentSettings(false).create()) {
            TestServerContext server = world.getServer();
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            List<BlockPos> filled = new ArrayList<>();
            MockPlayer operator = server.computeOnServer(running -> {
                BlockPos bay = Colony.anchor(running, ColonyAnchor.HANGAR).orElseThrow();
                MockPlayer mock = MockPlayers.join(
                        running, "held-up", running.overworld(), Vec3.atBottomCenterOf(bay.offset(12, 0, 12)));
                running.getPlayerList().getPlayers().forEach(player -> player.setGameMode(GameType.SURVIVAL));
                running.getPlayerList().op(mock.player().nameAndId());
                fillTheHangar(running, bay, filled);
                BlockPos ground = ObjectiveLines.digGround(running).orElseThrow();
                for (int aside = -4; aside <= 4; aside++) {
                    running.overworld()
                            .setBlockAndUpdate(ground.offset(aside, -6, 0), Blocks.CHEST.defaultBlockState());
                }
                return mock;
            });
            server.runCommand("deepcharter start layer_3");
            ClientWait.until(
                    context,
                    "the shafts dug as far as they can be, and everybody signed on with a Mole",
                    () -> server.computeOnServer(running -> {
                        Started started = started(running);
                        return started.isDug()
                                && started.players().size() == CREW
                                && started.players().stream()
                                        .allMatch(
                                                id -> Hangar.moleOf(running, id).isPresent());
                    }),
                    () -> server.computeOnServer(running -> started(running).toString()));
            context.waitTicks(60); // tick-wait: two more looks for room, which must not repeat the line
            server.runOnServer(running -> {
                require(started(running).unfitted().size() == CREW, "a Prospector stands in a full hangar");
                heard(operator, "The hangar has no room for your Prospector", 1);
                heard(operator, "Later start: something built is in the way", 1);
                filled.forEach(pos -> running.overworld().removeBlock(pos, false));
            });
            ClientWait.until(
                    context,
                    "the Prospectors, once there is room",
                    () -> server.computeOnServer(
                            running -> started(running).unfitted().isEmpty()),
                    () -> server.computeOnServer(running -> started(running).toString()));
            server.runOnServer(running -> operator.leave());
        }
    }

    private static Started started(MinecraftServer server) {
        return StartData.get(server).started().orElseThrow();
    }

    private static void heard(MockPlayer mock, String start, int times) {
        List<String> chat =
                mock.chatMessages().stream().map(line -> line.getString()).toList();
        require(
                chat.stream().filter(line -> line.startsWith(start)).count() == times,
                "\"" + start + "\" should come " + times + " times: " + chat);
    }

    /** Blocks in every place a pod could stand but one for each player's Mole, in the bay and before its door. */
    private static void fillTheHangar(MinecraftServer server, BlockPos bay, List<BlockPos> filled) {
        ServerLevel level = server.overworld();
        List<AABB> kept = new ArrayList<>();
        for (int i = 0; i < CREW; i++) {
            Vec3 slot = Hangar.freeSlot(
                            level,
                            bay,
                            Chassis.MOLE,
                            at -> kept.stream().noneMatch(box -> box.inflate(1).intersects(moleAt(at))))
                    .orElseThrow();
            kept.add(moleAt(slot));
        }
        for (BlockPos middle : Stream.of(bay, bay.east(16)).toList()) {
            for (BlockPos pos : BlockPos.betweenClosed(middle.offset(-8, 1, -8), middle.offset(8, 1, 8))) {
                if (level.getBlockState(pos).isAir() && kept.stream().noneMatch(box -> box.intersects(new AABB(pos)))) {
                    level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
                    filled.add(pos.immutable());
                }
            }
        }
    }

    private static AABB moleAt(Vec3 at) {
        double half = Chassis.MOLE.width() / 2;
        return new AABB(at.x - half, at.y, at.z - half, at.x + half, at.y + Chassis.MOLE.height(), at.z + half);
    }
}
