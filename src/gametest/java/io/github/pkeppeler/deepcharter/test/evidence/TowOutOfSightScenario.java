package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.ui.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveMemory;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.MoleIssue;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.pod.TowCablesProbe;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.EntityHitResult;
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
    /** Client ticks after the bay speaks, within the three seconds its line stays. */
    private static final int MOVED_TICKS = 20;
    /** Blocks from the tug the Mole on its cable starts. */
    private static final int BESIDE = 3;
    /** Blocks from the Mole's middle the player stands to click it. */
    private static final double REACH = 3.5;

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
                                tug.level().dimension(), tug.blockPosition().south(BACK)),
                        GlobalPos.of(tug.level().dimension(), tug.blockPosition()));
                player(server).startRiding(tug);
            });
            stage.shot("01-tow-stuck-on-the-way");
            Vec3 slot = singleplayer
                    .getServer()
                    .computeOnServer(server -> Hangar.freeSlot(server.overworld(), bay, Chassis.TUG)
                            .orElseThrow());
            singleplayer.getServer().runOnServer(server -> tug(server).setPos(slot));
            stage.clear();
            // As the bay speaks: its line is on the action bar for three seconds, every ten.
            ClientWait.until(context, "the bay's line about the stuck tow", TowOutOfSightScenario::baySpeaks);
            context.waitTicks(MOVED_TICKS); // tick-wait: the view and the objective line catch up with the move
            screenshot(context, "02-tow-stuck-in-the-bay");
            stage.stand();
            stage.still(Vec3.atBottomCenterOf(bay.east(DOORWAY)), WEST, "03-tow-stuck-on-foot");
            freeByAClick(context, singleplayer);
            stage.shot("04-tow-freed-on-foot");
        }
    }

    /**
     * A Mole on the tug's cable in place of the line, which the player beside it frees as a player does: a click on it
     * with the tow cable, which stays in their hand.
     */
    private static void freeByAClick(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        UUID towed = singleplayer.getServer().computeOnServer(server -> {
            PodEntity tug = tug(server);
            PodTowing.releaseTowed(tug);
            PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
            pod.setPos(tug.position().add(BESIDE, 0, 0));
            server.overworld().addFreshEntity(pod);
            PodTowing.attach(tug, pod);
            return pod.getUUID();
        });
        context.waitTicks(ObjectiveLineStage.SETTLE_TICKS); // tick-wait: the tow settles on its line
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            Vec3 middle = TestEntities.require(server.overworld(), towed)
                    .getBoundingBox()
                    .getCenter();
            Vec3 feet = new Vec3(middle.x + REACH, player.getY(), middle.z);
            Vec3 look = middle.subtract(feet.add(0, player.getEyeHeight(), 0));
            float pitch = (float) -Math.toDegrees(Math.atan2(look.y, look.horizontalDistance()));
            player.teleportTo(server.overworld(), feet.x, feet.y, feet.z, Set.of(), WEST, pitch, true);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
        });
        ClientWait.until(
                context,
                "the crosshair on the tow, the cable in hand",
                client -> client.hitResult instanceof EntityHitResult hit
                        && hit.getEntity().getUUID().equals(towed)
                        && ClientSession.player(client).getMainHandItem().is(PodRegistry.TOW_CABLE));
        context.getInput().pressKey(options -> options.keyUse);
        ClientWait.until(
                context,
                "the tow off its cable",
                () -> singleplayer
                        .getServer()
                        .computeOnServer(server ->
                                !PodTowing.isTowed(TestEntities.require(server.overworld(), towed, PodEntity.class))),
                () -> "the click did not free it");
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

    private static boolean baySpeaks(Minecraft client) {
        Component line = ((HudOverlayAccess) client.gui.hud).deepcharter$overlayMessage();
        return line != null
                && line.getContents() instanceof TranslatableContents words
                && words.getKey().equals("deepcharter.hangar.tug_tow_stuck");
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
