package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.layer.BlockReadoutHud;
import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.layer.BlockReadouts.Readout;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LatticeLook;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.OreBlock;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.MineTour;
import io.github.pkeppeler.deepcharter.test.support.MineTour.Leg;
import io.github.pkeppeler.deepcharter.test.support.RefusalScene;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Evidence scenario "lattice-crew" (#2563): what a crew in a Badger reads and sees on its way into layer 5. The drill's
 * page at the upgrade terminal, the breach from below with the Basin over it, the drop through it with its chat line,
 * the lines on hornfels while the drill works, the ores of the Switchboard beside a placed lamp, and the explored map
 * down to the last floor.
 */
public class LatticeCrewScenario extends EvidenceScenario {
    private static final int COLUMN = 1000;
    private static final int SEARCH = 48;
    /** The most rows of rock dug through between the water and the crust. */
    private static final int MOST_ROCK = 60;

    /** Rows of the shaft under the breach. */
    private static final int DROP = 16;

    private static final int CRUST_TOP = CampaignBands.LAYER_4.minY() + CampaignBands.crustRows();

    @Override
    protected String name() {
        return "lattice-crew";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (MineTour tour = new MineTour();
                TestSingleplayerContext singleplayer = context.worldBuilder()
                        .setUseConsistentSettings(false)
                        .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                        .create()) {
            awaitWorld(context);
            TestServerContext server = singleplayer.getServer();
            drillPage(context, server);
            BlockPos breach = openTheBreach(context, singleplayer);
            int badger = dropAndDrill(context, singleplayer, breach);
            theBreachFromBelow(context, singleplayer, breach);
            theMap(context, singleplayer, tour, breach, badger);
            oresByALamp(context, singleplayer);
        }
    }

    // seats-pod: it parks a pod on the pad with nobody aboard, so no seat waits on the light
    private void drillPage(ClientGameTestContext context, TestServerContext server) {
        BlockPos terminal = server.computeOnServer(world -> {
            BlockPos at = RefusalScene.stage(world);
            ServerPlayer player = RefusalScene.player(world);
            player.setPermanentlyInvulnerable(true);
            PodEntity badger = TestEntities.create(PodRegistry.BADGER, world.overworld());
            badger.setPos(player.position().add(0, 0, 5));
            world.overworld().addFreshEntity(badger);
            ScannerPods.fit(world, player, badger, ComponentTrack.DRILL, 4);
            // Each layer's transmission would cover the stills.
            TransmissionCatalog.all()
                    .forEach(sent -> TransmissionData.get(world).fire(RefusalScene.charter(world), sent));
            return at;
        });
        // tick-wait: the notes of the steps done just now leave the screen
        context.waitTicks(300);
        RefusalScene.open(context, server, terminal, TerminalTypes.UPGRADE_TERMINAL, UpgradeScreen.class);
        RefusalScene.press(context, "DRILL");
        context.waitTicks(40); // tick-wait: the page types itself out
        screenshot(context, "drill-page-badger");
        context.setScreen(() -> null);
    }

    /** Opens the crust under deep water and a shaft under it as wide as a Badger's bore, its foot plain hornfels. */
    private static BlockPos openTheBreach(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            player(server).setGameMode(GameType.SPECTATOR);
            player(server).teleportTo(server.overworld(), COLUMN, CRUST_TOP + 6, COLUMN, Set.of(), 0f, 0f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        return singleplayer.getServer().computeOnServer(server -> {
            ServerLevel level = server.overworld();
            BlockPos at = underWater(level);
            // Plain rock round it all, so that no lava of the layer's runs in.
            for (BlockPos pos : BlockPos.betweenClosed(at.offset(-5, -DROP - 5, -5), at.offset(5, -4, 5))) {
                level.setBlock(pos, LayerBlocks.HORNFELS.defaultBlockState(), Block.UPDATE_ALL);
            }
            // The neighbours are told, so that water that can flow does.
            open(level, at.offset(-2, -DROP, -2), at.offset(1, 0, 1));
            for (int row : new int[] {-DROP + 5, -6, -2, 0}) {
                level.setBlock(at.offset(-2, row, 0), Blocks.LIGHT.defaultBlockState(), Block.UPDATE_ALL);
            }
            level.setBlock(
                    at.offset(0, 4, 0),
                    Blocks.LIGHT.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true),
                    Block.UPDATE_ALL);
            return at;
        });
    }

    /** Looks up through the open breach from the middle of the shaft, once the water has had time to come down it. */
    private void theBreachFromBelow(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos breach) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            player.setGameMode(GameType.SPECTATOR);
            player.teleportTo(
                    server.overworld(),
                    breach.getX(),
                    breach.getY() - 9,
                    breach.getZ() - 1.2,
                    Set.of(),
                    0f,
                    -72f,
                    true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        // tick-wait: ten times as long as water takes to run to the foot
        context.waitTicks(200);
        ClientWait.until(context, "the breach drawn", ClientWait::isWorldDrawn);
        int wet = singleplayer.getServer().computeOnServer(server -> {
            int count = 0;
            for (BlockPos pos : BlockPos.betweenClosed(breach.offset(-3, -DROP, -3), breach.offset(3, 0, 3))) {
                count += server.overworld().getFluidState(pos).is(FluidTags.WATER) ? 1 : 0;
            }
            return count;
        });
        if (wet > 0) {
            throw new AssertionError(wet + " cells under the breach are wet");
        }
        ClientChecks.withHudHidden(context, () -> screenshot(context, "breach-from-below"));
    }

    /**
     * The middle of a hole through the crust's top row, where the fewest rows of rock lie between it and open water;
     * the hole through those is dug and flooded.
     */
    private static BlockPos underWater(ServerLevel level) {
        BlockPos best = BlockPos.ZERO;
        int least = Integer.MAX_VALUE;
        for (int x = COLUMN - SEARCH; x <= COLUMN + SEARCH; x += 2) {
            for (int z = COLUMN - SEARCH; z <= COLUMN + SEARCH; z += 2) {
                for (int rows = 1; rows < Math.min(least, MOST_ROCK); rows++) {
                    BlockPos over = new BlockPos(x, CRUST_TOP - 1 + rows, z);
                    if (BlockPos.betweenClosedStream(over.offset(-1, 0, -1), over.offset(1, 4, 1))
                            .allMatch(cell -> level.getFluidState(cell).is(FluidTags.WATER))) {
                        least = rows;
                        best = over.atY(CRUST_TOP - 1);
                    }
                }
            }
        }
        if (least == Integer.MAX_VALUE) {
            throw new AssertionError("no open water over the crust near " + COLUMN);
        }
        for (BlockPos pos : BlockPos.betweenClosed(best.offset(-2, 1, -2), best.offset(1, Math.max(least, 6), 1))) {
            level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
        }
        return best;
    }

    private static void open(ServerLevel level, BlockPos from, BlockPos to) {
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    /** A Badger with the best drill it takes falls through the hole, lands on hornfels and drills; answers its id. */
    private int dropAndDrill(ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos breach) {
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel level = server.overworld();
            ServerPlayer player = player(server);
            player.setGameMode(GameType.SURVIVAL);
            PodEntity badger = TestEntities.create(PodRegistry.BADGER, level);
            badger.setPos(breach.getX(), breach.getY() + 1.5, breach.getZ());
            level.addFreshEntity(badger); // arrived-ok: the player looks up at the place from under it
            for (ComponentTrack track : List.of(
                    ComponentTrack.DRILL, ComponentTrack.HULL, ComponentTrack.FUEL_TANK, ComponentTrack.LIGHTS)) {
                ScannerPods.fit(server, player, badger, track, 4);
            }
            ScannerPods.mapParts(false).forEach(part -> ScannerPods.fit(server, player, badger, part, 1));
            ScannerPods.fit(server, player, badger, 3);
            badger.setNoGravity(true);
            badger.setFuel(100f);
            badger.setHull(badger.maxHull());
            if (!player.startRiding(badger)) {
                throw new AssertionError("the player could not mount the Badger");
            }
        });
        ClientWait.until(
                context,
                "the pilot in the Badger",
                client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
        // tick-wait: what the boarding brings (steps done, hints, a transmission) is said and put away first
        context.waitTicks(300);
        context.runOnClient(client -> {
            client.gui.hud.getChat().clearMessages(false);
            TransmissionOverlay.reset();
            ClientSession.player(client).setXRot(15f);
        });
        singleplayer
                .getServer()
                .runOnServer(server ->
                        TestEntities.vehicle(player(server), PodEntity.class).setNoGravity(false));
        tickFrames(context, 40);
        screenshot(context, "drop-chat-line");
        ClientWait.until(
                context,
                "the Badger on the shaft's foot",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                        && pod.onGround()
                        && pod.getY() < breach.getY() - DROP + 1);
        context.getInput().holdKey(options -> options.keySprint);
        tickFrames(context, 18);
        screenshot(context, "hornfels-first-slab-from-the-seat");
        ClientWait.until(context, "the short line at the second slab", client -> {
            Component line = ((HudOverlayAccess) client.gui.hud).deepcharter$overlayMessage();
            return line != null && line.getString().startsWith("Hornfels");
        });
        tickFrames(context, 6);
        screenshot(context, "hornfels-lines-from-the-seat");
        context.getInput().releaseKey(options -> options.keySprint);
        return singleplayer.getServer().computeOnServer(server -> {
            int id = TestEntities.vehicle(player(server), PodEntity.class).getId();
            player(server).stopRiding();
            return id;
        });
    }

    /** Flies a scanner down through the three zones and opens the map it leaves. */
    private void theMap(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            MineTour tour,
            BlockPos breach,
            int pod) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            player.setGameMode(GameType.SURVIVAL);
            PodEntity badger = TestEntities.require(server.overworld(), pod, PodEntity.class);
            badger.setNoGravity(true);
            if (!player.startRiding(badger)) {
                throw new AssertionError("the player could not board again");
            }
        });
        int x = breach.getX();
        int z = breach.getZ();
        int top = breach.getY() - DROP;
        int fields = TestLayers.zoneSpan(CampaignBands.LAYER_5, 0).low() + 30;
        int halls = TestLayers.zoneSpan(CampaignBands.LAYER_5, 1).low() + 40;
        int wells = TestLayers.zoneSpan(CampaignBands.LAYER_5, 2).low() + 30;
        tour.go(
                context,
                singleplayer,
                List.of(
                        new Leg(x, top, z, 3),
                        new Leg(x, fields, z, 3),
                        new Leg(x + 40, fields, z, 3),
                        new Leg(x, fields, z, 3),
                        new Leg(x, halls, z, 3),
                        new Leg(x - 40, halls, z, 3),
                        new Leg(x, halls, z, 3),
                        new Leg(x, wells, z, 3),
                        new Leg(x + 40, wells, z, 3),
                        new Leg(x, wells, z, 3)));
        context.getInput().resizeWindow(1280, 720);
        context.waitTicks(20);
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the map open", client -> client.gui.screen() instanceof ExploredViewScreen);
        BlockPos middle = new BlockPos(x, (CampaignBands.LAYER_5.minY() + CampaignBands.LAYER_5.maxY()) / 2, z);
        mapStill(context, "map-layer-5", middle, 4);
        mapStill(context, "map-geode-fields-and-halls", new BlockPos(x, (fields + halls) / 2, z), 7);
        context.setScreen(() -> null);
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(10);
    }

    private void mapStill(ClientGameTestContext context, String name, BlockPos at, int zoom) {
        context.runOnClient(client -> {
            ExploredViewScreen map = ClientSession.screen(client, ExploredViewScreen.class);
            map.enlarge(1);
            map.zoomTo(zoom);
            map.moveTo(at);
        });
        context.waitTicks(100); // tick-wait: the picture works its pieces out over some frames
        resizedStill(context, name);
    }

    /** Every ore of the Switchboard in its rock, by torches and by a floodlight, which take the zone's block light. */
    private void oresByALamp(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        List<OreType> ores = List.of(
                OreType.RUBY,
                OreType.FERMIUM,
                OreType.EINSTEINIUM,
                OreType.EMERALD,
                OreType.NOBELIUM,
                OreType.MENDELEVIUM,
                OreType.LAWRENCIUM);
        BlockPos eye = TestLayers.inLook(LatticeLook.SWITCHBOARD).offset(COLUMN + 60, 0, COLUMN);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            player.stopRiding();
            player.setGameMode(GameType.SPECTATOR);
            player.teleportTo(
                    server.overworld(), eye.getX() + 0.5, eye.getY() - 1, eye.getZ() + 0.5, Set.of(), 0f, 8f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel level = server.overworld();
            for (BlockPos pos : BlockPos.betweenClosed(eye.offset(-7, -4, -3), eye.offset(7, 4, 6))) {
                level.setBlock(pos, LayerBlocks.HORNFELS.defaultBlockState(), Block.UPDATE_ALL);
            }
            open(level, eye.offset(-5, -2, -1), eye.offset(5, 2, 4));
            for (int i = 0; i < 2 * ores.size(); i++) {
                BlockPos at = eye.offset(-4 + i * 4 % 9, 1 - i * 4 / 9 % 3, 5);
                level.setBlockAndUpdate(
                        at,
                        ((OreBlock) OreRegistry.block(ores.get(i % ores.size())))
                                .in(LayerBlocks.HORNFELS.defaultBlockState()));
            }
        });
        for (Block lamp : List.of(Blocks.TORCH, ColonyKit.FLOODLIGHT)) {
            singleplayer.getServer().runOnServer(server -> {
                for (int across : new int[] {-3, 0, 3}) {
                    server.overworld().setBlock(eye.offset(across, -2, 4), lamp.defaultBlockState(), Block.UPDATE_ALL);
                }
            });
            context.waitTicks(40); // tick-wait: the light is sent and drawn again
            ClientWait.until(context, "the ores drawn", ClientWait::isWorldDrawn);
            screenshot(context, "switchboard-ores-by-" + (lamp == Blocks.TORCH ? "torch" : "floodlight"));
        }
        // On foot before the bare rock at the end of the wall.
        singleplayer.getServer().runOnServer(server -> {
            player(server).setGameMode(GameType.SURVIVAL);
            player(server)
                    .teleportTo(
                            server.overworld(),
                            eye.getX() - 4.5,
                            eye.getY() - 2,
                            eye.getZ() + 2.5,
                            Set.of(),
                            0f,
                            0f,
                            true);
        });
        ClientWait.until(
                context,
                "what the readout says of hornfels",
                client -> BlockReadoutHud.looked(client).flatMap(Readout::hint).isPresent());
        context.waitTicks(20); // tick-wait: the readout fades in
        screenshot(context, "hornfels-readout-on-foot");
    }

    private static ServerPlayer player(MinecraftServer server) {
        return RefusalScene.player(server);
    }
}
