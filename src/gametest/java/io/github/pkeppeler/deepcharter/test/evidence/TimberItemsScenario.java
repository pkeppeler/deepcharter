package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CataloguePanel;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueScreens;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueState;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.test.support.CatalogueScene;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "timber-items" (#2443): what the parts catalogue says of salvage timber to a crew that has held
 * nothing and to one that holds a beam; then the beam, the post, the boards and the boat in the hotbar and each in the
 * hand, before a set of them with one beam lying along it and one lying away, by one level 12 lamp.
 */
public class TimberItemsScenario extends EvidenceScenario {
    private static final BlockPos ROOM = new BlockPos(2600, LAYER_ROOM_Y, 2600);
    private static final int LAMP = 12;
    private static final int LIT = 6;
    private static final int SETTLE_TICKS = 40;

    @Override
    protected String name() {
        return "timber-items";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        TextureTestWorld.open(context, shot -> screenshot(context, shot), world -> {
            world.settleLimit(300);
            world.serverDo(server -> player(server.getPlayerList().getPlayers()).setGameMode(GameType.SURVIVAL));
            catalogue(context, world);
            hands(context, world);
            frame(context);
        });
    }

    private void catalogue(ClientGameTestContext context, TextureTestWorld world) {
        Item timber = SurfaceBlocks.SALVAGE_TIMBER.asItem();
        context.runOnClient(client -> CatalogueScreens.resetState());
        CatalogueScene.openInventory(context);
        CataloguePanel panel = CatalogueScene.panel(context);
        ClientWait.until(
                context,
                "the recipes every crew knows",
                client -> !panel.catalogue().items().isEmpty());
        look(context, panel, timber, "catalogue-new-crew");
        world.serverDo(server -> player(server.getPlayerList().getPlayers())
                .getInventory()
                .setItem(0, new ItemStack(SurfaceBlocks.TIMBER_BEAM)));
        ClientWait.until(
                context,
                "the boards' recipe, taught by a beam",
                client -> !panel.catalogue().recipesFor(timber).isEmpty());
        look(context, panel, timber, "catalogue-with-a-beam");
        context.setScreen(() -> null);
    }

    private void look(ClientGameTestContext context, CataloguePanel panel, Item item, String shot) {
        CatalogueScene.parkCursor(context, CatalogueScene.layout(context, panel));
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            panel.state().look(panel.catalogue(), item, CatalogueState.Mode.RECIPES);
        });
        context.waitTicks(2); // tick-wait: the console draws the lookup
        screenshot(context, shot);
    }

    private void hands(ClientGameTestContext context, TextureTestWorld world) {
        world.serverDo(server -> {
            ServerLevel level = TestLayers.level(server, 1);
            TextureTestWorld.loadChunks(level, ROOM, 2);
            RoomCarver.carve(level, ROOM.offset(-4, 0, -4), ROOM.offset(4, 3, 3), Blocks.AIR.defaultBlockState());
            for (int y = 0; y < 3; y++) {
                set(level, ROOM.offset(-2, y, 1), SurfaceBlocks.TIMBER_BEAM);
                set(level, ROOM.offset(2, y, 1), SurfaceBlocks.TIMBER_POST);
            }
            for (int x = -3; x <= 3; x++) {
                set(level, ROOM.offset(x, 3, 1), SurfaceBlocks.SALVAGE_TIMBER);
            }
            for (int x = -1; x <= 1; x++) {
                lay(level, ROOM.offset(x, 0, 2), Direction.Axis.X);
            }
            lay(level, ROOM.offset(0, 0, 1), Direction.Axis.Z);
            ServerPlayer player = player(server.getPlayerList().getPlayers());
            player.setGameMode(GameType.CREATIVE);
            player.getInventory().clearContent();
            List<Item> held = held();
            for (int i = 0; i < held.size(); i++) {
                player.getInventory().setItem(i, new ItemStack(held.get(i)));
            }
        });
        Vec3 middle = Vec3.atBottomCenterOf(ROOM);
        world.view(1, middle.add(0, 2, -2.2), middle.add(0, 1, 1.5), SETTLE_TICKS);
        world.serverDo(server -> TestLayers.level(server, 1)
                .setBlock(ROOM.offset(0, 2, 0), TextureTestWorld.lamp(LAMP), Block.UPDATE_ALL));
        ClientWait.until(
                context,
                "the lamp's light on the set",
                client -> ClientSession.player(client).level().getBrightness(LightLayer.BLOCK, ROOM.offset(0, 1, 0))
                        >= LIT);
        List<String> shots = List.of("hand-beam", "hand-post", "hand-boards", "hand-boat");
        for (int i = 0; i < shots.size(); i++) {
            int slot = i;
            context.runOnClient(
                    client -> ClientSession.player(client).getInventory().setSelectedSlot(slot));
            context.waitTicks(SETTLE_TICKS); // tick-wait: the hand comes up with the item, its name still shown
            ClientChecks.withHudShown(context, () -> world.still(shots.get(slot)));
        }
    }

    private static List<Item> held() {
        return List.of(
                SurfaceBlocks.TIMBER_BEAM.asItem(),
                SurfaceBlocks.TIMBER_POST.asItem(),
                SurfaceBlocks.SALVAGE_TIMBER.asItem(),
                Items.DARK_OAK_BOAT);
    }

    private static void set(ServerLevel level, BlockPos pos, Block block) {
        level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_ALL);
    }

    private static void lay(ServerLevel level, BlockPos pos, Direction.Axis axis) {
        level.setBlock(
                pos,
                SurfaceBlocks.TIMBER_BEAM.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis),
                Block.UPDATE_ALL);
    }

    private static ServerPlayer player(List<ServerPlayer> players) {
        return players.getFirst();
    }
}
