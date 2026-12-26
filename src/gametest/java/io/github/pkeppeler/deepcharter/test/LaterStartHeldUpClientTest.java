package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.LaterStartCases.started;
import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterEvents;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractActions;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLines;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.start.StartData.Started;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * {@code /deepcharter start} where something is in the way (#2345): a hangar with room for the crew's Moles alone, and
 * a chest in the ground of every place a shaft could go. Each is told to the one who can do something about it, once,
 * and the pods come as soon as there is room. Then what can be in the way of a player who joins later: an application
 * that waits, one to another charter, an error, and a charter that everybody has left.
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
            server.runCommand("deepcharter start layer_4");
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
                List<Chassis> bigger = started(running).players().stream()
                        .map(player -> LaterStartCases.chassisOf(running, player))
                        .filter(chassis -> !chassis.equals(Chassis.MOLE))
                        .toList();
                require(bigger.size() == CREW, "this needs a bigger pod in every kit, and they have " + bigger);
                require(started(running).unfitted().size() == CREW, "a bigger pod stands in a full hangar");
                String theirs = Component.translatable("deepcharter.chassis."
                                + LaterStartCases.chassisOf(
                                                running, operator.player().getUUID())
                                        .id())
                        .getString();
                heard(operator, "The hangar has no room for your " + theirs, 1);
                heard(operator, "Later start: something built is in the way", 1);
                filled.forEach(pos -> running.overworld().removeBlock(pos, false));
            });
            ClientWait.until(
                    context,
                    "the bigger pods, once there is room",
                    () -> server.computeOnServer(
                            running -> started(running).unfitted().isEmpty()),
                    () -> server.computeOnServer(running -> started(running).toString()));
            anApplicationIsApproved(context, server);
            whoeverCannotBeSignedOnIsLeftAlone(context, server);
            nobodyIsSignedOnToADormantCharter(context, server);
            server.runOnServer(running -> operator.leave());
        }
    }

    /** One who has applied to a charter that takes applications has their share as anybody has. */
    private static void anApplicationIsApproved(ClientGameTestContext context, TestServerContext server) {
        MockPlayer applicant = server.computeOnServer(running -> {
            Charter charter = charter(running);
            require(
                    Charters.setOpen(running, charter.director().orElseThrow(), false)
                            .isEmpty(),
                    "the charter does not close");
            MockPlayer mock = join(running, "applicant");
            require(
                    Charters.signOn(running, mock.player().getUUID(), charter.id())
                            .isEmpty(),
                    "the application is refused");
            return mock;
        });
        ClientWait.until(
                context,
                "the applicant's share",
                () -> server.computeOnServer(running -> started(running)
                                .players()
                                .contains(applicant.player().getUUID())
                        && charter(running).roster().contains(applicant.player().getUUID())),
                () -> server.computeOnServer(running -> started(running).toString()));
        server.runOnServer(running -> {
            require(Charters.leave(running, applicant.player().getUUID()).isEmpty(), "the applicant cannot leave it");
            applicant.leave();
        });
    }

    /**
     * One who has applied to another charter is told so where they are. One whose sign-on throws has been to town by
     * then, and is not taken there again.
     */
    private static void whoeverCannotBeSignedOnIsLeftAlone(ClientGameTestContext context, TestServerContext server) {
        AtomicReference<Optional<UUID>> broken = new AtomicReference<>(Optional.empty());
        CharterEvents.JOINED.register((running, charter, player) -> {
            if (broken.get().equals(Optional.of(player))) {
                throw new IllegalStateException("a sign-on that fails, for the test");
            }
        });
        List<MockPlayer> mocks = server.computeOnServer(running -> {
            CharterId others = CharterId.random();
            UUID founder = UUID.randomUUID();
            require(Charters.found(running, founder, "Others", others).isEmpty(), "no second charter");
            require(Charters.setOpen(running, founder, false).isEmpty(), "the second charter does not close");
            MockPlayer applied = join(running, "applied");
            require(Charters.signOn(running, applied.player().getUUID(), others).isEmpty(), "it takes no application");
            MockPlayer failing = join(running, "failing");
            broken.set(Optional.of(failing.player().getUUID()));
            return List.of(applied, failing);
        });
        Vec3 square =
                server.computeOnServer(running -> mocks.getFirst().player().position());
        ClientWait.until(
                context,
                "both to be given up",
                () -> server.computeOnServer(running -> mocks.stream()
                        .allMatch(mock -> started(running)
                                .refused()
                                .contains(mock.player().getUUID()))),
                () -> server.computeOnServer(running -> started(running).toString()));
        server.runOnServer(running -> {
            require(mocks.getFirst().player().position().distanceTo(square) < 2, "the applicant was moved");
            mocks.getLast().player().teleportTo(square.x, square.y, square.z);
        });
        context.waitTicks(260); // tick-wait: past the time after which a player who has not come is sent again
        server.runOnServer(running -> {
            heard(mocks.getFirst(), "You have no share of the later start: You have already applied to a charter", 1);
            heard(mocks.getLast(), "You have no share of the later start: something went wrong", 1);
            mocks.forEach(mock -> {
                ServerPlayer player = mock.player();
                require(player.position().distanceTo(square) < 2, "somebody was moved to " + player.position());
                require(!started(running).players().contains(player.getUUID()), "somebody given up has a share");
                mock.leave();
            });
        });
    }

    /** With everybody gone from the charter, one who joins is told so once and stays where they are. */
    private static void nobodyIsSignedOnToADormantCharter(ClientGameTestContext context, TestServerContext server) {
        MockPlayer late = server.computeOnServer(running -> {
            List.copyOf(charter(running).roster())
                    .forEach(member ->
                            require(Charters.leave(running, member).isEmpty(), "somebody cannot leave the charter"));
            require(charter(running).dormant(), "the charter still has a crew");
            // On the town's contract terminal: the square the others join on buries one who stands there.
            MockPlayer mock = join(running, "too-late");
            mock.teleportTo(
                    running.overworld(),
                    Vec3.atBottomCenterOf(contractTerminal(running).above()),
                    0f,
                    0f);
            return mock;
        });
        Vec3 stood = server.computeOnServer(running -> late.player().position());
        context.waitTicks(260); // tick-wait: past the time after which a player who has not come is sent again
        server.runOnServer(running -> {
            heard(
                    late,
                    "You have no share of the later start: your crew's charter is dormant."
                            + " Start or join a charter at the contract terminal.",
                    1);
            require(
                    late.player().position().distanceTo(stood) < 2,
                    "a player who cannot be signed on is moved to "
                            + late.player().position());
            require(!started(running).players().contains(late.player().getUUID()), "and has a share");
            require(late.player().isAlive(), "the joiner is dead");
            // The step the line names.
            BlockPos terminal = contractTerminal(running);
            CompoundTag args = new CompoundTag();
            args.putString(ContractActions.NAME_KEY, "Latecomers");
            require(
                    Terminals.act(late.player(), terminal, ContractActions.FOUND, args)
                            .isEmpty(),
                    "the joiner cannot start a charter at the contract terminal");
            require(Charters.readableCharterOf(running, late.player().getUUID()).isPresent(), "and has none");
            late.leave();
        });
    }

    private static BlockPos contractTerminal(MinecraftServer server) {
        return Colony.anchor(server, ColonyAnchor.CONTRACT_TERMINAL).orElseThrow();
    }

    private static MockPlayer join(MinecraftServer server, String name) {
        BlockPos square = Colony.placed(server).orElseThrow().center().above();
        MockPlayer mock = MockPlayers.join(server, name, server.overworld(), Vec3.atBottomCenterOf(square));
        mock.player().setGameMode(GameType.SURVIVAL);
        return mock;
    }

    private static Charter charter(MinecraftServer server) {
        return Charters.findOrThrow(server, started(server).charter().orElseThrow())
                .orElseThrow();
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
