package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.pad.PadScreen;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.pad.PadRegistry;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.OutpostScene.Scene;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** The pads in a client world: an outpost hall with its plate, a woken Hoist House and a pilot on the plate. */
public final class PadScene {
    /** The plate's floor block, from the hall's floor middle. */
    private static final BlockPos PLATE = new BlockPos(-3, 0, 0);

    private PadScene() {}

    /** Builds the hall of {@code scene}, wakes the Hoist House and sets the first player's plate in the hall. */
    public static void build(MinecraftServer server, Scene scene) {
        OutpostScene.build(server, scene);
        TestMoney.deposit(server, scene.charter(), 10_000);
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        if (!Buildings.wake(player, Building.HOIST_HOUSE)) {
            throw new AssertionError("the Hoist House should wake");
        }
        setPlate(server, scene);
    }

    /** Sets the charter's plate in the hall, from the first player's hand. */
    public static void setPlate(MinecraftServer server, Scene scene) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        BlockPos floor = scene.floor().offset(PLATE);
        ItemStack plate = new ItemStack(PadRegistry.PLATE_ITEM);
        player.setItemInHand(InteractionHand.MAIN_HAND, plate);
        plate.useOn(new UseOnContext(
                player,
                InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(floor), Direction.UP, floor, false)));
    }

    /** A pod of the charter on the plate with the first player at its controls, facing the pump. */
    // seats-pod: parks and boards a pod in the hall; callers wait for the light of the carved hall first
    public static PodEntity seatOnPlate(MinecraftServer server, Scene scene) {
        OutpostScene.standIn(server, scene, -2.5, 0.5, 180f, 5f);
        PodEntity pod = OutpostScene.parkPod(server, scene, -2.5, 0.5, 100f);
        pod.setYRot(180f);
        if (!server.getPlayerList().getPlayers().getFirst().startRiding(pod)) {
            throw new AssertionError("the pilot could not mount the pod");
        }
        return pod;
    }

    /** Opens the pump at {@code pump} and presses PADS. */
    public static void openPads(ClientGameTestContext context, BlockPos pump) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(pump)));
        ClientWait.screen(context, FuelPumpScreen.class);
        context.waitTicks(5);
        context.clickScreenButton("PADS");
        ClientWait.screen(context, PadScreen.class);
    }
}
