package io.github.pkeppeler.deepcharter.test.evidence;

import static io.github.pkeppeler.deepcharter.test.evidence.ObjectiveLineStage.SETTLE_TICKS;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionDismissKeys;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveMemory;
import io.github.pkeppeler.deepcharter.hangar.MoleIssue;
import io.github.pkeppeler.deepcharter.hangar.SpareFuel;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HaulRoadPins;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "objective-line-states" (#2339), the second half of "objective-line": the line on a Mole that is
 * falling, low on fuel or full, on a sale, hidden and shown again, and in debt. The wrecks and tugs are
 * {@link ObjectiveLineWrecksScenario}.
 */
public class ObjectiveLineStatesScenario extends EvidenceScenario {
    private static final float NORTH = 180f;

    private static final int SMALL_WIDTH = 640;
    private static final int SMALL_HEIGHT = 480;
    private static final int WINDOW_WIDTH = 854;
    private static final int WINDOW_HEIGHT = 480;
    /** How far under the dig ground the states of the mine are shown, and the room cleared there. */
    private static final int DEEP = 30;

    private static final int ROOM = 3;

    /** High enough over the pad that the Mole is still falling when its still is taken, and still in the town. */
    private static final int DROP = 40;

    private static final int FALLING_TICKS = 12;

    @Override
    protected String name() {
        return "objective-line-states";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        // The first still is on the road, which a client test's world is built without unless asked for.
        HaulRoadPins.built = true;
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            ObjectiveLineStage stage = new ObjectiveLineStage(
                    context, singleplayer, () -> frame(context), name -> screenshot(context, name));
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().setGameMode(GameType.SURVIVAL));
            stage.watch(SETTLE_TICKS);
            stage.found();
            fallingAtTheGate(stage);
            laterStates(stage);
        } finally {
            HaulRoadPins.built = false;
        }
    }

    /** A first Mole driven from the motor pool, falling over the dark town's pad with no thrust. */
    private void fallingAtTheGate(ObjectiveLineStage stage) {
        ClientGameTestContext context = stage.context();
        TestSingleplayerContext singleplayer = stage.singleplayer();
        Vec3 stall = singleplayer
                .getServer()
                .computeOnServer(server -> Vec3.atBottomCenterOf(
                        HaulRoad.of(server).orElseThrow().stalls().getFirst().pos()));
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .teleportTo(server.overworld(), stall.x, stall.y, stall.z, Set.of(), NORTH, 0f, true));
        stage.watch(SETTLE_TICKS * 2);
        BlockPos pad = stage.anchor(ColonyAnchor.HANGAR).south(8);
        Vec3 high = Vec3.atBottomCenterOf(pad.above(DROP));
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            // The pool may have issued it already.
            MoleIssue.issue(server, player);
            PodEntity mole = ObjectiveLineStage.mole(server);
            SpareFuel.hand(server, player);
            mole.setFuel(PodTuning.DEFAULT.shell().fullFuel());
            mole.setPos(high);
            player.teleportTo(server.overworld(), high.x, high.y, high.z, Set.of(), NORTH, 0f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer
                .getServer()
                .runOnServer(server ->
                        server.getPlayerList().getPlayers().getFirst().startRiding(ObjectiveLineStage.mole(server)));
        stage.watch(FALLING_TICKS);
        stage.clear();
        screenshot(context, "24-falling-at-the-gate");
        // Out and both set down before the pad is reached: landing that hard would wreck her with her pilot aboard.
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.stopRiding();
            player.teleportTo(
                    server.overworld(), pad.getX() + 0.5, pad.getY(), pad.getZ() + 0.5, Set.of(), NORTH, 0f, true);
            PodEntity mole = ObjectiveLineStage.mole(server);
            mole.setPos(Vec3.atBottomCenterOf(
                    Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow()));
            mole.setDeltaMovement(Vec3.ZERO);
            mole.resetFallDistance();
            mole.setHull(mole.maxHull());
            player.getInventory().clearContent();
            player.getInventory().add(new ItemStack(TownFuse.ITEM));
            player.teleportTo(
                    server.overworld(), pad.getX() + 0.5, pad.getY(), pad.getZ() + 0.5, Set.of(), NORTH, 0f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            if (!Terminals.powerOn(player)) {
                throw new AssertionError("the power should go on");
            }
            player.getInventory().clearContent();
            ObjectiveMemory.change(player, memory -> memory.withWalked());
        });
        context.waitTicks(singleplayer.getServer().computeOnServer(TownLights::lightingTicks)
                + SETTLE_TICKS); // tick-wait: the light runs out from the breaker over a fixed time
        stage.done("back_online/power_town", "meet_the_mole/board_mole");
    }

    /** Low fuel, a full hold and the way up from the shaft; selling, buying, a wreck, hiding and a small window. */
    private void laterStates(ObjectiveLineStage stage) {
        ClientGameTestContext context = stage.context();
        TestSingleplayerContext singleplayer = stage.singleplayer();
        // Well under the dig ground.
        Vec3 deep = singleplayer
                .getServer()
                .computeOnServer(server -> Vec3.atBottomCenterOf(ColonyLayout.read(server)
                        .digYard()
                        .orElseThrow()
                        .middle(Colony.placed(server).orElseThrow().center())
                        .below(DEEP)));
        stage.done("fuel_is_life/fly_mole", "fuel_is_life/drill_down");
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ObjectiveMemory.change(player, memory -> memory.withFlown().withDrilled());
            PodEntity mole = ObjectiveLineStage.mole(server);
            BlockPos floor = BlockPos.containing(deep);
            BlockPos.betweenClosed(floor.offset(-ROOM, 0, -ROOM), floor.offset(ROOM, ROOM, ROOM))
                    .forEach(pos -> server.overworld().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
            BlockPos.betweenClosed(floor.offset(-ROOM, -1, -ROOM), floor.offset(ROOM, -1, ROOM))
                    .forEach(pos -> server.overworld().setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState()));
            mole.setPos(deep);
            player.teleportTo(server.overworld(), deep.x, deep.y, deep.z, Set.of(), NORTH, 0f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = ObjectiveLineStage.mole(server);
            server.getPlayerList().getPlayers().getFirst().startRiding(mole);
            // A first Mole carries spare fuel in her fuel slot, which she feeds herself from when low.
            PodFuelSlot.container(mole).clearContent();
            mole.setFuel(PodTuning.DEFAULT.shell().fullFuel()
                    * PodTuning.DEFAULT.fuel().lowFuelPercent()
                    / 100);
        });
        stage.shot("11-low-fuel");
        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = ObjectiveLineStage.mole(server);
            mole.setFuel(PodTuning.DEFAULT.shell().fullFuel());
            for (int ore = 0; ore < PodStats.of(mole).cargoSlots(); ore++) {
                mole.cargo().tryAdd(mole, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            }
        });
        stage.shot("12-hold-full");
        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = ObjectiveLineStage.mole(server);
            mole.cargo().takeAll(mole, HoldReason.DUMPED);
            mole.cargo().tryAdd(mole, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
        });
        stage.shot("13-the-way-up");

        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.stopRiding();
            PodEntity mole = ObjectiveLineStage.mole(server);
            mole.cargo().takeAll(mole, HoldReason.DUMPED);
            mole.setPos(Vec3.atBottomCenterOf(
                    Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow()));
            player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
        });
        stage.done("fuel_is_life/return_to_colony");
        BlockPos processor = stage.anchor(ColonyAnchor.ORE_PROCESSOR);
        stage.still(Vec3.atBottomCenterOf(processor.south(4)), NORTH, "14-sell");
        stage.done("every_sale_counts/sell_ore");
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            TestMoney.deposit(
                    server,
                    Charters.charterOfOrThrow(server, player.getUUID())
                            .orElseThrow()
                            .id(),
                    500);
        });
        stage.still(Vec3.atBottomCenterOf(processor.south(4)), NORTH, "15-at-the-terminals");
        // Nothing over the line first: Z drops a message or a popup before it hides the line.
        stage.shot("15-buy");
        press(context);
        stage.watch(SETTLE_TICKS / 2);
        screenshot(context, "16-hidden");
        press(context);
        stage.watch(SETTLE_TICKS / 2);
        screenshot(context, "17-shown-again");

        inDebt(stage);
    }

    /** What a scanner costs a charter in debt, asked of a pilot under the dig ground with a part-full hold. */
    private void inDebt(ObjectiveLineStage stage) {
        ClientGameTestContext context = stage.context();
        TestSingleplayerContext singleplayer = stage.singleplayer();
        stage.done("seeing_below/install_scanner");
        stand(singleplayer);
        Vec3 deep = underTheDigGround(singleplayer);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            Charter charter = ObjectiveLineStage.charter(server);
            if (charter.account() > 0) {
                TestMoney.spend(server, charter.id(), charter.account());
            }
            TestMoney.borrow(server, charter.id(), 2000);
            player.getInventory().clearContent();
            PodEntity mole = ObjectiveLineStage.mole(server);
            mole.setPos(deep);
            mole.cargo().takeAll(mole, HoldReason.DUMPED);
            for (int ore = 0; ore < 5; ore++) {
                mole.cargo().tryAdd(mole, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            }
            player.teleportTo(server.overworld(), deep.x, deep.y, deep.z, Set.of(), NORTH, 0f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer
                .getServer()
                .runOnServer(server ->
                        server.getPlayerList().getPlayers().getFirst().startRiding(ObjectiveLineStage.mole(server)));
        stage.shot("29-in-debt");
        context.getInput().resizeWindow(SMALL_WIDTH, SMALL_HEIGHT);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the GUI lays out at the new size
        stage.clear();
        resizedStill(context, "29b-debt-320-wide");
        stand(singleplayer);
        // Dry on open ground with no tug out, on foot beside her: the line prices the tug.
        Vec3 out = singleplayer
                .getServer()
                .computeOnServer(server -> Vec3.atBottomCenterOf(ColonyLayout.read(server)
                        .digYard()
                        .orElseThrow()
                        .middle(Colony.placed(server).orElseThrow().center())
                        .above()));
        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = ObjectiveLineStage.mole(server);
            mole.setPos(out);
            PodFuelSlot.container(mole).clearContent();
            mole.setFuel(0f);
            mole.setStranded(true);
            server.getPlayerList()
                    .getPlayers()
                    .getFirst()
                    .teleportTo(server.overworld(), out.x, out.y, out.z + 4, Set.of(), NORTH, 0f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        // No frames at this size: a recording's are all one size.
        context.waitTicks(SETTLE_TICKS); // tick-wait: the line is sent and drawn
        stage.clear();
        context.waitTicks(SETTLE_TICKS); // tick-wait: the frame after the overlays are gone
        resizedStill(context, "30-dry-away-320-wide");
        context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the GUI lays out at the old size again
    }

    private static Vec3 underTheDigGround(TestSingleplayerContext singleplayer) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> Vec3.atBottomCenterOf(ColonyLayout.read(server)
                        .digYard()
                        .orElseThrow()
                        .middle(Colony.placed(server).orElseThrow().center())
                        .below(DEEP)));
    }

    private static void press(ClientGameTestContext context) {
        context.getInput().pressKey(TransmissionDismissKeys.DISMISS);
        context.waitTicks(2); // tick-wait: the key is consumed on the next client tick
    }

    /** Off the pod, which stays where it is. */
    private static void stand(TestSingleplayerContext singleplayer) {
        singleplayer
                .getServer()
                .runOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().stopRiding());
    }
}
