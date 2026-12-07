package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "company-inventory-screens" (#1838): the player's inventory and the remaining vanilla
 * container screens on the Company panel that the furnace and chest took in #1421 (ADR 0134). Stills:
 *
 * <ul>
 *   <li>{@code chest-gui} then {@code inventory-gui}: a chest's screen and then the player's own, which no
 *       longer switch styles;
 *   <li>{@code inventory-gui-stocked}: the inventory with armour, an offhand item and the 2x2 grid filled, so
 *       every slot of its own shows an item;
 *   <li>{@code hopper-gui}, {@code dispenser-gui}, {@code dropper-gui} and {@code shulker-box-gui};
 *   <li>{@code creative-items-gui}, {@code creative-search-gui} and {@code creative-inventory-gui}: the
 *       creative screen's three backgrounds with its tabs and scroller.
 * </ul>
 *
 * The furnace, chest and hopper ride in the hotbar, so every screen shows item icons in the player's rows.
 */
public class CompanyInventoryScreensScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 10;
    /** The blocks stand in a row this far apart, east of the plain's middle, and the camera this far south of them. */
    private static final int APART = 2;

    private static final double BACK = 4;
    private static final double EYE = 1.6;

    @Override
    protected String name() {
        return "company-inventory-screens";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        TextureTestWorld.open(context, shot -> screenshot(context, shot), world -> {
            BlockPos chest = BlockPos.containing(world.regolithPlain());
            BlockPos hopper = chest.east(APART);
            BlockPos dispenser = hopper.east(APART);
            BlockPos dropper = dispenser.east(APART);
            BlockPos shulker = dropper.east(APART);
            world.serverDo(server -> build(server.overworld(), chest, hopper, dispenser, dropper, shulker));
            world.serverDo(server -> stockHotbar(player(server)));
            // The test world starts in creative, where the inventory key opens the creative screen: survival first.
            gameMode(world, context, GameType.SURVIVAL);
            Vec3 middle = Vec3.atBottomCenterOf(dispenser);
            world.view(0, middle.add(0, EYE, BACK), middle, SETTLE_TICKS);

            screen(world, context, chest, "chest-gui");
            context.setScreen(() -> new InventoryScreen(ClientSession.player(Minecraft.getInstance())));
            ClientWait.screen(context, InventoryScreen.class);
            context.waitTicks(SETTLE_TICKS);
            still(world, context, "inventory-gui");
            context.setScreen(() -> null);
            world.serverDo(server -> wear(player(server)));
            context.setScreen(() -> new InventoryScreen(ClientSession.player(Minecraft.getInstance())));
            ClientWait.screen(context, InventoryScreen.class);
            context.waitTicks(SETTLE_TICKS);
            still(world, context, "inventory-gui-stocked");
            context.setScreen(() -> null);

            screen(world, context, hopper, "hopper-gui");
            screen(world, context, dispenser, "dispenser-gui");
            screen(world, context, dropper, "dropper-gui");
            screen(world, context, shulker, "shulker-box-gui");

            gameMode(world, context, GameType.CREATIVE);
            creative(world, context, CreativeModeTabs.BUILDING_BLOCKS, "creative-items-gui");
            creative(world, context, CreativeModeTabs.SEARCH, "creative-search-gui");
            creative(world, context, CreativeModeTabs.INVENTORY, "creative-inventory-gui");
        });
    }

    /** Shoots the still and adds it to the GIF as a frame. */
    private void still(TextureTestWorld world, ClientGameTestContext context, String still) {
        world.still(still);
        frame(context);
    }

    private static void gameMode(TextureTestWorld world, ClientGameTestContext context, GameType mode) {
        world.serverDo(server -> player(server).setGameMode(mode));
        ClientWait.until(
                context,
                "the player in " + mode.getName(),
                client -> client.gameMode != null && client.gameMode.getPlayerMode() == mode);
    }

    private void screen(TextureTestWorld world, ClientGameTestContext context, BlockPos at, String still) {
        world.serverDo(server -> open(server, at));
        context.waitTicks(SETTLE_TICKS);
        still(world, context, still);
        world.serverDo(server -> player(server).closeContainer());
        context.waitTicks(SETTLE_TICKS);
    }

    /** Opens the creative inventory on {@code tab}, which the screen selects only through a private method. */
    private void creative(
            TextureTestWorld world, ClientGameTestContext context, ResourceKey<CreativeModeTab> tab, String still) {
        context.setScreen(() -> {
            Minecraft client = Minecraft.getInstance();
            return new CreativeModeInventoryScreen(
                    ClientSession.player(client),
                    ClientSession.connection(client).enabledFeatures(),
                    client.options.operatorItemsTab().get());
        });
        ClientWait.screen(context, CreativeModeInventoryScreen.class);
        context.runOnClient(client -> selectTab(
                ClientSession.screen(client, CreativeModeInventoryScreen.class),
                BuiltInRegistries.CREATIVE_MODE_TAB.getValueOrThrow(tab)));
        context.waitTicks(SETTLE_TICKS);
        still(world, context, still);
        context.setScreen(() -> null);
    }

    private static void selectTab(CreativeModeInventoryScreen screen, CreativeModeTab tab) {
        try {
            Method select = CreativeModeInventoryScreen.class.getDeclaredMethod("selectTab", CreativeModeTab.class);
            select.setAccessible(true);
            select.invoke(screen, tab);
        } catch (InvocationTargetException e) {
            throw new IllegalStateException(
                    "selecting the creative tab " + tab.getDisplayName().getString(), e);
        } catch (ReflectiveOperationException e) {
            throw new LinkageError("the creative inventory has no method selectTab; the scenario calls it by name", e);
        }
    }

    /** A chest, a hopper, a dispenser, a dropper and a shulker box, west to east, each facing the camera. */
    private static void build(
            ServerLevel level,
            BlockPos chest,
            BlockPos hopper,
            BlockPos dispenser,
            BlockPos dropper,
            BlockPos shulker) {
        level.setBlock(
                chest, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
        level.setBlock(
                hopper,
                Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN),
                Block.UPDATE_ALL);
        BlockState south = Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.SOUTH);
        level.setBlock(dispenser, south, Block.UPDATE_ALL);
        level.setBlock(
                dropper,
                Blocks.DROPPER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.SOUTH),
                Block.UPDATE_ALL);
        level.setBlock(
                shulker,
                Blocks.SHULKER_BOX.defaultBlockState().setValue(ShulkerBoxBlock.FACING, Direction.UP),
                Block.UPDATE_ALL);
    }

    /** The furnace, chest and hopper in the hotbar, so every screen still shows item icons in the player's rows. */
    private static void stockHotbar(ServerPlayer player) {
        player.getInventory().setItem(1, new ItemStack(Items.FURNACE));
        player.getInventory().setItem(2, new ItemStack(Items.CHEST, 4));
        player.getInventory().setItem(3, new ItemStack(Items.HOPPER));
        player.getInventory().setItem(12, new ItemStack(Items.COAL, 32));
    }

    /** Armour, an offhand torch and planks in the 2x2 grid, so the inventory's own slots each hold an item. */
    private static void wear(ServerPlayer player) {
        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TORCH, 8));
        player.inventoryMenu.getCraftSlots().setItem(0, new ItemStack(Items.OAK_PLANKS));
        player.inventoryMenu.getCraftSlots().setItem(1, new ItemStack(Items.OAK_PLANKS));
    }

    private static void open(MinecraftServer server, BlockPos at) {
        ServerLevel level = server.overworld();
        MenuProvider menu = Objects.requireNonNull(
                level.getBlockState(at).getMenuProvider(level, at), () -> "no menu at " + at.toShortString());
        player(server).openMenu(menu);
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
