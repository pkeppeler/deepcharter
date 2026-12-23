package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.inventory.SignEditScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Client GameTest for #2270: a right-click with a stalk sign in hand puts it up and opens its edit screen, whose
 * picture of the sign is the mod's own file, and what is typed there is on the sign once the screen is closed.
 */
public class StalkSignClientTest implements FabricClientGameTest {
    /** The platform hangs this far over where the player spawns, clear of the town's roofs. */
    private static final int PLATFORM_UP = 60;

    private static final int PLATFORM_REACH = 3;
    /** Looking south from here meets the top of the platform two blocks off. */
    private static final float LOOK_DOWN = 39;

    private static final String TEXT = "mind the gap";
    private static final Identifier PICTURE =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "textures/gui/signs/stalk.png");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(context, "the player", client -> client.player != null && client.level != null);
            BlockPos stand = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                ServerLevel level = player.level();
                BlockPos at = player.blockPosition().above(PLATFORM_UP);
                for (BlockPos pos : BlockPos.betweenClosed(
                        at.offset(-PLATFORM_REACH, -1, -PLATFORM_REACH),
                        at.offset(PLATFORM_REACH, -1, PLATFORM_REACH))) {
                    level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
                }
                player.teleportTo(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, Set.of(), 0, LOOK_DOWN, true);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(BuiltInRegistries.ITEM.getValue(id())));
                return at;
            });
            ClientWait.arrived(context, singleplayer.getServer());
            BlockPos sign = stand.south(2);
            ClientWait.until(
                    context,
                    "the crosshair on the platform, the sign in hand",
                    client -> client.player != null
                            && client.player.getMainHandItem().is(BuiltInRegistries.ITEM.getValue(id()))
                            && client.hitResult instanceof BlockHitResult hit
                            && hit.getBlockPos().equals(sign.below()));
            RealInput.click(context, InputConstants.MOUSE_BUTTON_RIGHT);
            ClientWait.screen(context, SignEditScreen.class);
            require(
                    context.computeOnClient(client ->
                            client.getResourceManager().getResource(PICTURE).isPresent()),
                    "the edit screen draws " + PICTURE + ", which the mod ships");
            RealInput.type(context, TEXT);
            RealInput.key(context, InputConstants.KEY_ESCAPE, 0);
            ClientWait.until(context, "the edit screen closed", client -> client.gui.screen() == null);
            ClientWait.until(
                    context,
                    "the text on the sign, from the server",
                    client -> client.level != null
                            && client.level.getBlockEntity(sign) instanceof SignBlockEntity written
                            && written.getText(SignTextSlot.BACK).getMessages(false).stream()
                                    .map(Component::getString)
                                    .toList()
                                    .equals(List.of("", "", "", ""))
                            && written.getText(SignTextSlot.FRONT)
                                    .getMessages(false)
                                    .getFirst()
                                    .getString()
                                    .equals(TEXT));
        }
    }

    private static Identifier id() {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "stalk_sign");
    }
}
