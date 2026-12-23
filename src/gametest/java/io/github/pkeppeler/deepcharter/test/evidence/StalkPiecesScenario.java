package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueKeys;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CatalogueLayout;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.CataloguePanel;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.SpecSheetScreen;
import io.github.pkeppeler.deepcharter.test.support.CatalogueScene;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.inventory.SignEditScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "stalk-pieces" (#2270): a shed and its yard on the regolith plain, built of every piece stalk
 * planks make. Stills:
 *
 * <ul>
 *   <li>{@code shed}: all of it; {@code door-closed} and {@code door-open}: the door, with the pressure plate, the
 *       button and the wall sign beside it;
 *   <li>{@code signs}: the standing sign, written on; {@code button}: the button, close to; {@code fence}: the fence
 *       and its gate, open;
 *   <li>{@code stairs-slabs}: a flight of stairs up to slabs; {@code trapdoors}: one shut, one open;
 *   <li>{@code sign-edit}: the sign's edit screen; {@code catalogue}: the parts catalogue searched for "stalk" by a
 *       player who holds stalk planks only;
 *   <li>{@code plate-slip}: the slip the first crafted pressure plate shows, and {@code plate-sheet}: the spec sheet
 *       the key then opens.
 * </ul>
 */
public class StalkPiecesScenario extends EvidenceScenario {
    /** The shed's walls run this far each side of its door, and this far back. */
    private static final int HALF = 2;

    private static final int DEEP = 3;
    private static final int WALL = 3;
    /** The yard's fence stands this far south of the shed's front, and this far each side of the gate. */
    private static final int YARD = 5;

    private static final int YARD_HALF = 5;
    private static final int PAD = 9;
    private static final int PAD_FOOTING = 4;
    private static final int LAMP = 15;
    private static final int SETTLE_TICKS = 10;
    private static final int HOLD_FRAMES = 12;

    @Override
    protected String name() {
        return "stalk-pieces";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        TextureTestWorld.open(context, shot -> screenshot(context, shot), world -> {
            BlockPos door = BlockPos.containing(world.regolithPlain());
            world.serverDo(server -> build(server.overworld(), door));
            Vec3 at = Vec3.atBottomCenterOf(door);

            look(world, at.add(5.5, 4.2, 9.5), at.add(0, 1, 1), "shed");
            tickFrames(context, HOLD_FRAMES);
            look(world, at.add(0.9, 1.7, 3.4), at.add(0, 1.1, 0), "door-closed");
            tickFrames(context, HOLD_FRAMES);
            world.serverDo(server -> openDoor(server.overworld(), door));
            look(world, at.add(0.9, 1.7, 3.4), at.add(0, 1.1, 0), "door-open");
            tickFrames(context, HOLD_FRAMES);
            look(world, at.add(3.6, 1.6, 4.3), at.add(3, 0.8, 2), "signs");
            look(world, at.add(1.9, 1.6, 2.3), at.add(1, 1.45, 0.5), "button");
            look(world, at.add(2, 1.9, YARD + 3), at.add(0, 0.6, YARD), "fence");
            look(world, at.add(-2.2, 2.2, 3.8), at.add(-4.6, 0.7, 0), "stairs-slabs");
            look(world, at.add(-1.6, 2, 5), at.add(-2.5, 0.2, 2.6), "trapdoors");

            BlockPos sign = signAt(door);
            world.serverDo(server -> {
                ServerPlayer player = player(server);
                if (server.overworld().getBlockEntity(sign) instanceof SignBlockEntity entity) {
                    entity.setAllowedPlayerEditor(player.getUUID());
                    player.openTextEdit(entity, SignTextSlot.FRONT);
                }
            });
            ClientWait.screen(context, SignEditScreen.class);
            world.still("sign-edit");
            context.setScreen(() -> null);

            catalogue(context, world);
        });
    }

    private void catalogue(ClientGameTestContext context, TextureTestWorld world) {
        world.serverDo(server -> {
            ServerPlayer player = player(server);
            player.setGameMode(GameType.SURVIVAL);
            player.getInventory().clearContent();
            player.getInventory().setItem(0, new ItemStack(item("stalk_planks"), 32));
        });
        Item stairs = item("stalk_stairs");
        CatalogueScene.openInventory(context);
        CataloguePanel panel = CatalogueScene.panel(context);
        ClientWait.until(
                context,
                "the stairs' recipe, taught by the planks",
                client -> !panel.catalogue().recipesFor(stairs).isEmpty());
        CatalogueLayout layout = CatalogueScene.layout(context, panel);
        CatalogueScene.clearSearch(context, panel);
        CatalogueScene.hover(context, layout.shelf().search());
        RealInput.click(context, InputConstants.MOUSE_BUTTON_LEFT);
        RealInput.type(context, "stalk");
        CatalogueScene.parkCursor(context, layout);
        context.runOnClient(client -> client.gui.toastManager().clear());
        context.waitTicks(SETTLE_TICKS);
        screenshot(context, "catalogue");

        // Two planks side by side in the inventory's grid, by the server's real crafting path.
        Item plate = item("stalk_pressure_plate");
        world.serverDo(server -> {
            ServerPlayer player = player(server);
            InventoryMenu menu = player.inventoryMenu;
            menu.getSlot(1).set(new ItemStack(item("stalk_planks")));
            menu.getSlot(2).set(new ItemStack(item("stalk_planks")));
            menu.clicked(0, 0, ContainerInput.PICKUP, player);
            menu.setCarried(ItemStack.EMPTY);
        });
        // A hidden HUD does not run the toasts.
        ClientChecks.withHudShown(context, () -> {
            ClientWait.until(
                    context,
                    "the plate's slip, slid all the way in",
                    client -> DrawnText.of(graphics -> client.gui.toastManager().extractRenderState(graphics)).stream()
                            .anyMatch(text -> text.box().x() >= 0
                                    && text.text()
                                            .contains(new ItemStack(plate)
                                                    .getHoverName()
                                                    .getString())));
            context.waitTicks(SETTLE_TICKS);
            screenshot(context, "plate-slip");
        });
        context.setScreen(() -> null);
        context.getInput().pressKey(CatalogueKeys.SPEC_SHEET);
        ClientWait.screen(context, SpecSheetScreen.class);
        context.runOnClient(client -> client.gui.toastManager().clear());
        context.waitTicks(SETTLE_TICKS);
        screenshot(context, "plate-sheet");
        context.setScreen(() -> null);
    }

    private static void look(TextureTestWorld world, Vec3 eye, Vec3 target, String still) {
        world.view(0, eye, target, SETTLE_TICKS);
        world.still(still);
    }

    private static BlockPos signAt(BlockPos door) {
        return door.offset(3, 0, 2);
    }

    private static void build(ServerLevel level, BlockPos door) {
        // The plain is not quite flat: the yard stands on a pad of the door's ground, with open air above it.
        BlockState ground = level.getBlockState(door.below());
        for (BlockPos column : BlockPos.betweenClosed(door.offset(-PAD, 0, -PAD), door.offset(PAD, 0, PAD + 2))) {
            for (int down = 1; down <= PAD_FOOTING; down++) {
                set(level, column.below(down), ground);
            }
            for (int up = 0; up < PAD_FOOTING; up++) {
                set(level, column.above(up), Blocks.AIR.defaultBlockState());
            }
        }
        for (int x : new int[] {-6, -2, 2, 6}) {
            for (int z : new int[] {2, 5, 8}) {
                set(level, door.offset(x, 4, z), TextureTestWorld.lamp(LAMP));
            }
        }
        shed(level, door);
        yard(level, door);
    }

    private static void shed(ServerLevel level, BlockPos door) {
        BlockState planks = state("stalk_planks");
        for (BlockPos pos : BlockPos.betweenClosed(door.offset(-HALF, 0, -DEEP), door.offset(HALF, WALL - 1, 0))) {
            boolean inside = Math.abs(pos.getX() - door.getX()) < HALF
                    && pos.getZ() < door.getZ()
                    && pos.getZ() > door.getZ() - DEEP;
            set(level, pos, inside ? Blocks.AIR.defaultBlockState() : planks);
        }
        // The roof: stairs along the front and the back, slabs between.
        for (int x = -HALF; x <= HALF; x++) {
            set(level, door.offset(x, WALL, 0), facing("stalk_stairs", Direction.NORTH));
            set(level, door.offset(x, WALL, -DEEP), facing("stalk_stairs", Direction.SOUTH));
            for (int z = 1; z < DEEP; z++) {
                set(level, door.offset(x, WALL, -z), slab(SlabType.TOP));
            }
        }
        BlockState shut = facing("stalk_door", Direction.NORTH);
        set(level, door.above(), Blocks.AIR.defaultBlockState());
        level.setBlock(door, shut, Block.UPDATE_CLIENTS);
        set(level, door.above(), shut.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
        set(level, door.south(), state("stalk_pressure_plate"));
        set(
                level,
                door.offset(1, 1, 1),
                facing("stalk_button", Direction.SOUTH).setValue(BlockStateProperties.ATTACH_FACE, AttachFace.WALL));
        BlockPos wallSign = door.offset(-1, 1, 1);
        set(level, wallSign, facing("stalk_wall_sign", Direction.SOUTH));
        write(level, wallSign, "", "Night shift", "knock first", "");
    }

    private static void yard(ServerLevel level, BlockPos door) {
        for (int x = -YARD_HALF; x <= YARD_HALF; x++) {
            set(
                    level,
                    door.offset(x, 0, YARD),
                    x == 0
                            ? facing("stalk_fence_gate", Direction.NORTH).setValue(BlockStateProperties.OPEN, true)
                            : state("stalk_fence"));
        }
        for (int z = YARD - 1; z >= YARD - 2; z--) {
            set(level, door.offset(-YARD_HALF, 0, z), state("stalk_fence"));
            set(level, door.offset(YARD_HALF, 0, z), state("stalk_fence"));
        }
        set(level, signAt(door), state("stalk_sign").setValue(BlockStateProperties.ROTATION_16, 0));
        write(level, signAt(door), "Stalk yard", "Mind the", "shaft", "");
        // A flight of stairs up to a landing of slabs, west of the shed.
        set(level, door.offset(-4, 0, 1), facing("stalk_stairs", Direction.NORTH));
        set(level, door.offset(-5, 0, 1), facing("stalk_stairs", Direction.NORTH));
        set(level, door.offset(-4, 0, 0), slab(SlabType.DOUBLE));
        set(level, door.offset(-5, 0, 0), slab(SlabType.DOUBLE));
        set(level, door.offset(-4, 1, 0), slab(SlabType.BOTTOM));
        set(level, door.offset(-5, 1, 0), slab(SlabType.BOTTOM));
        // One hatch shut over the ground, one open against it.
        BlockState hatch = facing("stalk_trapdoor", Direction.NORTH).setValue(BlockStateProperties.HALF, Half.BOTTOM);
        set(level, door.offset(-2, 0, 3), hatch);
        set(level, door.offset(-3, 0, 3), hatch.setValue(BlockStateProperties.OPEN, true));
    }

    private static void openDoor(ServerLevel level, BlockPos door) {
        for (BlockPos half : List.of(door, door.above())) {
            level.setBlock(
                    half,
                    level.getBlockState(half).setValue(BlockStateProperties.OPEN, true),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    private static void write(ServerLevel level, BlockPos at, String... lines) {
        if (!(level.getBlockEntity(at) instanceof SignBlockEntity sign)) {
            throw new AssertionError("no sign at " + at.toShortString());
        }
        List<Component> text =
                Stream.of(lines).<Component>map(Component::literal).toList();
        sign.setText(new SignText(text, text, DyeColor.BLACK, false), SignTextSlot.FRONT);
    }

    /** Sets a block joined to its neighbours, as one placed by hand is. */
    private static void set(ServerLevel level, BlockPos at, BlockState state) {
        level.setBlock(at, Block.updateFromNeighbourShapes(state, level, at), Block.UPDATE_ALL);
    }

    private static BlockState slab(SlabType type) {
        return state("stalk_slab").setValue(BlockStateProperties.SLAB_TYPE, type);
    }

    private static BlockState facing(String path, Direction facing) {
        return state(path).setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
    }

    private static BlockState state(String path) {
        return Objects.requireNonNull(BuiltInRegistries.BLOCK.getValue(id(path)))
                .defaultBlockState();
    }

    private static Item item(String path) {
        return BuiltInRegistries.ITEM.getValue(id(path));
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
