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
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveMemory;
import io.github.pkeppeler.deepcharter.hangar.MoleIssue;
import io.github.pkeppeler.deepcharter.hangar.SpareFuel;
import io.github.pkeppeler.deepcharter.hangar.TowJobData;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HaulRoadPins;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "objective-line-states" (#2339), the second half of "objective-line": the line on a Mole that is
 * falling, low on fuel, full or bare, on a sale, a wreck, a tug, a tow and in debt.
 */
public class ObjectiveLineStatesScenario extends EvidenceScenario {
    private static final float NORTH = 180f;
    private static final float WEST = 90f;

    /** How far under the dig ground the states of the mine are shown, and the room cleared there. */
    private static final int DEEP = 30;

    private static final int ROOM = 3;
    private static final int SMALL_WIDTH = 640;
    private static final int SMALL_HEIGHT = 480;
    private static final int WINDOW_WIDTH = 854;
    private static final int WINDOW_HEIGHT = 480;
    /** East of the hangar, past where its console restores a wreck. */
    private static final int AWAY = 40;

    private static final int TUG_OFF = 4;
    /** Within a tow cable's reach. */
    private static final int ON_THE_CABLE = 3;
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
                mole.cargo().tryAdd(mole, OreRegistry.stack(OreType.IRONIUM));
            }
        });
        stage.shot("12-hold-full");
        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = ObjectiveLineStage.mole(server);
            mole.cargo().takeAll(mole);
            mole.cargo().tryAdd(mole, OreRegistry.stack(OreType.IRONIUM));
        });
        stage.shot("13-the-way-up");

        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.stopRiding();
            PodEntity mole = ObjectiveLineStage.mole(server);
            mole.cargo().takeAll(mole);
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

        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = ObjectiveLineStage.mole(server);
            mole.damageHull(mole.maxHull());
        });
        stage.shot("18-wreck");

        lostMole(stage);
        crewStates(stage);
    }

    /** The wreck away from the console: the line and the chat line after a respawn, and the free tug's line. */
    private void lostMole(ObjectiveLineStage stage) {
        ClientGameTestContext context = stage.context();
        TestSingleplayerContext singleplayer = stage.singleplayer();
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            BlockPos hangar = Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow();
            ObjectiveLineStage.mole(server).setPos(Vec3.atBottomCenterOf(hangar.east(AWAY)));
            ServerPlayerEvents.AFTER_RESPAWN.invoker().afterRespawn(player, player, false);
        });
        stage.shot("19-wreck-and-chat");
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            Charter charter =
                    Charters.charterOfOrThrow(server, player.getUUID()).orElseThrow();
            server.getDataStorage()
                    .computeIfAbsent(TowJobData.TYPE)
                    .put(new TowJobData.Job(
                            charter.id(),
                            Optional.empty(),
                            false,
                            false,
                            Optional.of(0),
                            false,
                            Optional.empty(),
                            true,
                            Optional.of(UUID.randomUUID())));
        });
        // A second notice, so that the chat beside the line is the free one.
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ObjectiveMemory.change(player, memory -> memory.withToldOfTug(false));
            ServerPlayerEvents.AFTER_RESPAWN.invoker().afterRespawn(player, player, false);
        });
        stage.shot("20-free-tug");
        context.getInput().resizeWindow(SMALL_WIDTH, SMALL_HEIGHT);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the GUI lays out at the new size
        resizedStill(context, "21-wreck-320-wide");
        context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the GUI lays out at the old size again
    }

    /** A bare Mole in a crew that has fitted a scanner, and a tug with nothing it can do. */
    private void crewStates(ObjectiveLineStage stage) {
        ClientGameTestContext context = stage.context();
        TestSingleplayerContext singleplayer = stage.singleplayer();
        stage.done("seeing_below/install_scanner");
        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = ObjectiveLineStage.mole(server);
            Wrecks.restore(mole, mole.maxHull());
            mole.setPos(Vec3.atBottomCenterOf(
                    Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow()));
        });
        BlockPos bay = stage.anchor(ColonyAnchor.HANGAR);
        stage.still(Vec3.atBottomCenterOf(bay.east(12)), WEST, "22-bare-mole");
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            Charter charter =
                    Charters.charterOfOrThrow(server, player.getUUID()).orElseThrow();
            HandbookChapters.all(server).stream()
                    .flatMap(chapter -> chapter.value().directives().stream())
                    .filter(entry -> !entry.id().getPath().equals("handbook/staying_safe/line_slab"))
                    .forEach(entry -> HandbookProgressData.get(server).complete(charter.id(), entry.id()));
            PodEntity tug = PodRegistry.TUG.create(server.overworld(), EntitySpawnReason.COMMAND);
            if (tug == null) {
                throw new AssertionError("no tug");
            }
            tug.setPos(ObjectiveLineStage.mole(server).position().add(0, 0, TUG_OFF));
            server.overworld().addFreshEntity(tug);
            player.startRiding(tug);
        });
        stage.watch(SETTLE_TICKS);
        stage.shot("23-grounded-tug");
        towingStates(stage);
    }

    /** A dry pod for a tug and on foot, a wreck on a Mole's cable, and what a scanner costs in debt. */
    private void towingStates(ObjectiveLineStage stage) {
        ClientGameTestContext context = stage.context();
        TestSingleplayerContext singleplayer = stage.singleplayer();
        // Open ground, out of the bay and past where the console restores a wreck.
        Vec3 out = singleplayer
                .getServer()
                .computeOnServer(server -> Vec3.atBottomCenterOf(ColonyLayout.read(server)
                        .digYard()
                        .orElseThrow()
                        .middle(Colony.placed(server).orElseThrow().center())
                        .above()));
        stand(singleplayer);
        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = ObjectiveLineStage.mole(server);
            mole.setPos(out);
            PodFuelSlot.container(mole).clearContent();
            mole.setFuel(0f);
            mole.setStranded(true);
        });
        stage.still(out.add(0, 0, ON_THE_CABLE + 1), NORTH, "25-dry-away");
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity tug = PodRegistry.TUG.create(server.overworld(), EntitySpawnReason.COMMAND);
            if (tug == null) {
                throw new AssertionError("no tug");
            }
            tug.setPos(out.add(ON_THE_CABLE, 0, 0));
            server.overworld().addFreshEntity(tug);
            player.startRiding(tug);
        });
        stage.shot("26-tug-to-a-dry-pod");
        singleplayer.getServer().runOnServer(server -> {
            PodEntity tug = (PodEntity) Objects.requireNonNull(
                    server.getPlayerList().getPlayers().getFirst().getVehicle(), "in the tug");
            PodTowing.attach(tug, ObjectiveLineStage.mole(server));
        });
        stage.shot("27-tug-tows-a-dry-pod");
        singleplayer.getServer().runOnServer(server -> PodTowing.detach(ObjectiveLineStage.mole(server)));
        stand(singleplayer);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity mole = ObjectiveLineStage.mole(server);
            mole.setPos(out);
            mole.setStranded(false);
            mole.setFuel(PodTuning.DEFAULT.shell().fullFuel());
            PodEntity wreck = PodRegistry.POD.create(server.overworld(), EntitySpawnReason.COMMAND);
            if (wreck == null) {
                throw new AssertionError("no pod");
            }
            wreck.setPos(out.add(ON_THE_CABLE, 0, 0));
            server.overworld().addFreshEntity(wreck);
            wreck.damageHull(wreck.maxHull());
            player.startRiding(mole);
            PodTowing.attach(mole, wreck);
        });
        // From behind her: the pod on her cable hangs where the first person view would be.
        context.getInput().pressKey(options -> options.keyTogglePerspective);
        stage.shot("28-mole-tows-a-wreck");
        context.getInput().pressKey(options -> options.keyTogglePerspective);
        context.getInput().pressKey(options -> options.keyTogglePerspective);
        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = ObjectiveLineStage.mole(server);
            PodTowing.towed(mole).forEach(wreck -> {
                PodTowing.detach(wreck);
                wreck.discard();
            });
            Charter charter = ObjectiveLineStage.charter(server);
            if (charter.account() > 0) {
                TestMoney.spend(server, charter.id(), charter.account());
            }
            TestMoney.borrow(server, charter.id(), 2000);
            mole.cargo().takeAll(mole);
            for (int ore = 0; ore < 5; ore++) {
                mole.cargo().tryAdd(mole, OreRegistry.stack(OreType.IRONIUM));
            }
        });
        Vec3 deep = singleplayer
                .getServer()
                .computeOnServer(server -> Vec3.atBottomCenterOf(ColonyLayout.read(server)
                        .digYard()
                        .orElseThrow()
                        .middle(Colony.placed(server).orElseThrow().center())
                        .below(DEEP)));
        stand(singleplayer);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ObjectiveLineStage.mole(server).setPos(deep);
            player.teleportTo(server.overworld(), deep.x, deep.y, deep.z, Set.of(), NORTH, 0f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer
                .getServer()
                .runOnServer(server ->
                        server.getPlayerList().getPlayers().getFirst().startRiding(ObjectiveLineStage.mole(server)));
        stage.shot("29-in-debt");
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
