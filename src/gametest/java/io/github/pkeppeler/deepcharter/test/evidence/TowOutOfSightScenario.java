package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveMemory;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.MoleIssue;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.pod.TowCablesProbe;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "tow-out-of-sight" (#2590): a rescue tug whose tow is far behind on ground that is not loaded, on
 * its way home and in the hangar bay, then on foot beside it once the tow is off the cable.
 *
 * <p>SHORTCUT: the tow is a line in the record of cables with no pod behind it, which is all the game knows of a tow
 * whose ground is not loaded.
 */
public class TowOutOfSightScenario extends EvidenceScenario {
    private static final float NORTH = 180f;
    private static final float WEST = 90f;
    /** Far outside what a test client's view keeps loaded. */
    private static final int BACK = 640;
    /** Blocks east of the bay's middle the player stands, in its doorway. */
    private static final int DOORWAY = 9;

    @Override
    protected String name() {
        return "tow-out-of-sight";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            ObjectiveLineStage stage = new ObjectiveLineStage(
                    context, singleplayer, () -> frame(context), name -> screenshot(context, name));
            singleplayer.getServer().runOnServer(server -> player(server).setGameMode(GameType.SURVIVAL));
            stage.found();
            BlockPos bay = stage.anchor(ColonyAnchor.HANGAR);
            singleplayer
                    .getServer()
                    .runOnServer(server -> player(server)
                            .teleportTo(
                                    server.overworld(),
                                    bay.getX() + 0.5,
                                    bay.getY(),
                                    bay.getZ() + 8.5,
                                    Set.of(),
                                    NORTH,
                                    0f,
                                    true));
            ClientWait.arrived(context, singleplayer.getServer());
            stage.powerTown();
            stage.done("back_online/power_town", "meet_the_mole/board_mole", "fuel_is_life/fly_mole");
            singleplayer.getServer().runOnServer(TowOutOfSightScenario::pilotWithATug);
            context.setScreen(() -> null);
            Vec3 out = stage.digGround(1);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = player(server);
                player.teleportTo(server.overworld(), out.x, out.y, out.z + 2, Set.of(), NORTH, 0f, true);
                tug(server).setPos(out);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                PodEntity tug = tug(server);
                PodTug.markLaunched(tug);
                TowCablesProbe.put(
                        server,
                        UUID.randomUUID(),
                        tug.getUUID(),
                        GlobalPos.of(
                                tug.level().dimension(), tug.blockPosition().south(BACK)));
                player(server).startRiding(tug);
            });
            stage.shot("01-tow-stuck-on-the-way");
            Vec3 slot = singleplayer
                    .getServer()
                    .computeOnServer(server -> Hangar.freeSlot(server.overworld(), bay, Chassis.TUG)
                            .orElseThrow());
            singleplayer.getServer().runOnServer(server -> tug(server).setPos(slot));
            stage.shot("02-tow-stuck-in-the-bay");
            stage.stand();
            stage.still(Vec3.atBottomCenterOf(bay.east(DOORWAY)), WEST, "03-tow-stuck-on-foot");
            singleplayer.getServer().runOnServer(server -> PodTowing.releaseTowed(tug(server)));
            stage.shot("04-tow-freed-on-foot");
        }
    }

    /** A pilot past their first flights, with their Mole in the bay and a tug they bought. */
    private static void pilotWithATug(MinecraftServer server) {
        ServerPlayer player = player(server);
        // The hangar may have issued it already.
        MoleIssue.issue(server, player);
        player.getInventory().clearContent();
        ObjectiveMemory.change(player, memory -> memory.withWalked().withFlown().withDrilled());
        TestMoney.deposit(server, ObjectiveLineStage.charter(server).id(), 500);
        BlockPos console = Hangar.consolePos(server).orElseThrow();
        player.teleportTo(
                server.overworld(),
                console.getX() + 0.5,
                console.getY(),
                console.getZ() + 2.5,
                Set.of(),
                NORTH,
                0f,
                true);
        Terminals.act(player, console, HangarTerminal.BUY_TUG, new CompoundTag())
                .ifPresent(refusal -> {
                    throw new AssertionError("the console should sell a tug: " + refusal);
                });
    }

    private static PodEntity tug(MinecraftServer server) {
        List<PodEntity> tugs = Hangar.loadedTugs(server, player(server));
        if (tugs.size() != 1) {
            throw new AssertionError("the player has one tug, not " + tugs.size());
        }
        return tugs.getFirst();
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
