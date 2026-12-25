package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientPacks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestPacks;
import java.util.List;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "salvage-timber" (#472): three looks of the plank a salvage crate drops, each as a 4 x 4 wall
 * between a piece of the town's own building kit, a crate and vanilla oak, in the lit town at night and underground
 * by a lamp; then all three side by side, and their icons beside the crate's other drops. The looks are a test pack
 * over birch, jungle and bamboo planks, which stand in for them, so no game code exists before one is picked. There
 * is no suit lamp yet: the underground light is the level 12 lamp the texture scenarios use.
 */
public class SalvageTimberScenario extends EvidenceScenario {
    /** A look's letter and the vanilla planks the test pack draws it over. */
    private record Look(String letter, Block standIn) {}

    private static final List<Look> LOOKS = List.of(
            new Look("a", Blocks.BIRCH_PLANKS),
            new Look("b", Blocks.JUNGLE_PLANKS),
            new Look("c", Blocks.BAMBOO_PLANKS));

    /** East and south of the colony's centre: where the walls stand, on the pad. */
    private static final BlockPos TOWN_OFFSET = new BlockPos(-8, 0, 12);

    private static final BlockPos CAVE = new BlockPos(3000, LAYER_ROOM_Y, 3000);
    private static final int WALL = 4;
    /** The room cleared round a scene, so that nothing of the town or the rock stands in front of the camera. */
    private static final int CLEAR_WEST = 3;

    private static final int CLEAR_EAST = 22;
    private static final int CLEAR_NORTH = 1;
    private static final int CLEAR_SOUTH = 13;
    private static final int CLEAR_HEIGHT = 6;
    private static final int LAMP = 12;
    private static final int SETTLE_TICKS = 40;

    @Override
    protected String name() {
        return "salvage-timber";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        TextureTestWorld.open(context, shot -> screenshot(context, shot), world -> {
            world.settleLimit(300);
            world.serverDo(
                    server -> Terminals.powerOn(player(server.getPlayerList().getPlayers())));
            int lighting = world.<Integer>serverGet(TownLights::lightingTicks);
            context.waitTicks(lighting + SETTLE_TICKS); // tick-wait: the town's lamps come on one after another
            BlockPos town = world.<BlockPos>serverGet(
                    server -> Colony.placed(server).orElseThrow().center().offset(TOWN_OFFSET));
            world.serverDo(server -> {
                ServerLevel cave = TestLayers.level(server, 1);
                TextureTestWorld.loadChunks(cave, CAVE, 2);
                RoomCarver.carve(
                        cave,
                        CAVE.offset(-CLEAR_WEST, 0, -CLEAR_NORTH),
                        CAVE.offset(CLEAR_EAST, CLEAR_HEIGHT, CLEAR_SOUTH),
                        Blocks.AIR.defaultBlockState());
                cave.setBlock(CAVE.offset(4, 3, 4), TextureTestWorld.lamp(LAMP), Block.UPDATE_ALL);
                cave.setBlock(CAVE.offset(13, 3, 4), TextureTestWorld.lamp(LAMP), Block.UPDATE_ALL);
            });
            ClientPacks.enable(context, TestPacks.TIMBER_LOOKS);
            try {
                shootScenes(world, "town", 0, town);
                shootScenes(world, "lamp", 1, CAVE);
                shootIcons(context, world);
            } finally {
                ClientPacks.disable(context, TestPacks.TIMBER_LOOKS);
            }
            frame(context);
        });
    }

    private static void shootScenes(TextureTestWorld world, String place, int layer, BlockPos origin) {
        for (Look look : LOOKS) {
            world.serverDo(server -> {
                ServerLevel level = TestLayers.level(server, layer);
                clear(level, origin);
                kitWall(level, origin);
                crates(level, origin.east(5));
                wall(level, origin.east(7), look.standIn());
                wall(level, origin.east(12), Blocks.OAK_PLANKS);
            });
            shoot(world, "look-" + look.letter() + "-" + place, layer, origin, 8, 8.5);
        }
        world.serverDo(server -> {
            ServerLevel level = TestLayers.level(server, layer);
            clear(level, origin);
            for (int i = 0; i < LOOKS.size(); i++) {
                wall(level, origin.east(i * (WALL + 1)), LOOKS.get(i).standIn());
            }
            wall(level, origin.east(LOOKS.size() * (WALL + 1)), Blocks.OAK_PLANKS);
        });
        shoot(world, "all-" + place, layer, origin, 9.5, 11);
    }

    /** Looks north at the point {@code east} blocks along the row, from {@code distance} blocks south of it. */
    private static void shoot(
            TextureTestWorld world, String still, int layer, BlockPos origin, double east, double distance) {
        Vec3 row = Vec3.atLowerCornerOf(origin).add(east, 0, 0.5);
        world.view(layer, row.add(0, 2.4, distance), row.add(0, 1.8, 0), SETTLE_TICKS);
        world.still(still);
    }

    private void shootIcons(ClientGameTestContext context, TextureTestWorld world) {
        world.serverDo(server -> {
            ServerPlayer player = player(server.getPlayerList().getPlayers());
            player.setGameMode(GameType.SURVIVAL);
            player.getInventory().clearContent();
            List<Item> planks = List.of(
                    Blocks.BIRCH_PLANKS.asItem(),
                    Blocks.JUNGLE_PLANKS.asItem(),
                    Blocks.BAMBOO_PLANKS.asItem(),
                    Blocks.OAK_PLANKS.asItem());
            // Top to bottom A, B, C and, in the hotbar, oak; each beside the crate's other drops.
            int[] firstSlot = {9, 18, 27, 0};
            List<String> drops = List.of(
                    "minecraft:stick",
                    "deepcharter:salvage_cloth",
                    "deepcharter:scrap_iron",
                    "deepcharter:scrap_copper",
                    "minecraft:redstone",
                    "deepcharter:company_ration");
            for (int row = 0; row < planks.size(); row++) {
                player.getInventory().setItem(firstSlot[row], new ItemStack(planks.get(row), 3));
                for (int i = 0; i < drops.size(); i++) {
                    Item drop = BuiltInRegistries.ITEM.getValue(Identifier.parse(drops.get(i)));
                    player.getInventory().setItem(firstSlot[row] + i + 1, new ItemStack(drop));
                }
            }
        });
        context.waitTicks(SETTLE_TICKS); // tick-wait: the items reach the client
        context.runOnClient(client -> client.gui.setScreen(new InventoryScreen(Objects.requireNonNull(client.player))));
        context.waitTicks(SETTLE_TICKS); // tick-wait: the screen is drawn
        screenshot(context, "icons");
        context.runOnClient(client -> client.gui.setScreen(null));
    }

    private static ServerPlayer player(List<ServerPlayer> players) {
        return players.getFirst();
    }

    private static void clear(ServerLevel level, BlockPos origin) {
        RoomCarver.carve(
                level,
                origin.offset(-CLEAR_WEST, 0, -CLEAR_NORTH),
                origin.offset(CLEAR_EAST, CLEAR_HEIGHT, CLEAR_SOUTH),
                Blocks.AIR.defaultBlockState());
    }

    private static void wall(ServerLevel level, BlockPos west, Block block) {
        for (int x = 0; x < WALL; x++) {
            for (int y = 0; y < WALL; y++) {
                level.setBlock(west.offset(x, y, 0), block.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
    }

    /** A wall of the town's kit: riveted plate under a hazard band, with a brass trim course. */
    private static void kitWall(ServerLevel level, BlockPos west) {
        wall(level, west, kit("riveted_plate"));
        for (int x = 0; x < WALL; x++) {
            level.setBlock(west.offset(x, 1, 0), kit("brass_trim").defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(west.offset(x, 3, 0), kit("hazard_band").defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    private static void crates(ServerLevel level, BlockPos at) {
        var crate = kit("salvage_crate")
                .defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
        level.setBlock(at, crate, Block.UPDATE_ALL);
        level.setBlock(at.above(), crate, Block.UPDATE_ALL);
    }

    private static Block kit(String path) {
        return BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path));
    }
}
