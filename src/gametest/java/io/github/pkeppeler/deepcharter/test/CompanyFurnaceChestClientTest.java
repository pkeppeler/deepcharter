package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.ChestRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.TrappedChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The Company furnace and chest as the client loads them (#1421, ADR 0133). The vanilla furnace draws the firebox from
 * the mod's own textures in every state, its firedoor glowing only while it burns; the vanilla chest draws the supply
 * crate through the mod's renderer, while the trapped chest keeps vanilla's; the chest item and the chest's breaking
 * bits are the crate's; and the furnace and chest screens draw on the mod's panels, not vanilla's grey ones.
 */
public class CompanyFurnaceChestClientTest implements FabricClientGameTest {
    private static final List<String> SCREENS = List.of(
            "textures/gui/container/furnace.png",
            "textures/gui/container/generic_54.png",
            "textures/gui/sprites/container/furnace/lit_progress.png",
            "textures/gui/sprites/container/furnace/burn_progress.png");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        context.runOnClient(CompanyFurnaceChestClientTest::expectTheFirebox);
        context.runOnClient(CompanyFurnaceChestClientTest::expectTheScreens);
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            context.waitTicks(1);
            context.runOnClient(CompanyFurnaceChestClientTest::expectTheCrate);
        }
    }

    private static List<BakedQuad> quads(BlockStateModelSet models, BlockState state) {
        List<BlockStateModelPart> parts = new ArrayList<>();
        models.get(state).collectParts(RandomSource.create(0), parts);
        List<BakedQuad> quads = new ArrayList<>();
        for (BlockStateModelPart part : parts) {
            for (Direction side : Direction.values()) {
                quads.addAll(part.getQuads(side));
            }
            quads.addAll(part.getQuads(null));
        }
        return quads;
    }

    private static Identifier name(TextureAtlasSprite sprite) {
        return sprite.contents().name();
    }

    private static void expectTheFirebox(Minecraft client) {
        BlockStateModelSet models = client.getModelManager().getBlockStateModelSet();
        for (BlockState state : Blocks.FURNACE.getStateDefinition().getPossibleStates()) {
            List<BakedQuad> quads = quads(models, state);
            require(!quads.isEmpty(), state + " draws nothing");
            for (BakedQuad quad : quads) {
                Identifier sprite = name(quad.materialInfo().sprite());
                require(
                        sprite.getNamespace().equals(DeepCharter.MOD_ID),
                        state + " draws " + sprite + ", not the firebox's own art");
            }
            boolean glows = quads.stream().anyMatch(quad -> quad.materialInfo().lightEmission() > 0);
            boolean lit = state.getValue(FurnaceBlock.LIT);
            require(glows == lit, state + (lit ? " burns with a dark firedoor" : " glows while it is cold"));
        }
        Identifier particle = name(models.get(Blocks.FURNACE.defaultBlockState())
                .particleMaterial()
                .sprite());
        require(particle.getNamespace().equals(DeepCharter.MOD_ID), "a broken furnace sheds " + particle);
    }

    private static void expectTheCrate(Minecraft client) {
        BlockEntityRenderer<ChestBlockEntity, ?> chest = client.getBlockEntityRenderDispatcher()
                .getRenderer(new ChestBlockEntity(BlockPos.ZERO, Blocks.CHEST.defaultBlockState()));
        require(
                chest != null && chest.getClass().getPackageName().startsWith("io.github.pkeppeler.deepcharter"),
                "the chest is drawn by "
                        + (chest == null ? "nothing" : chest.getClass().getName())
                        + ", not the supply crate's renderer");
        BlockEntityRenderer<TrappedChestBlockEntity, ?> trapped = client.getBlockEntityRenderDispatcher()
                .getRenderer(new TrappedChestBlockEntity(BlockPos.ZERO, Blocks.TRAPPED_CHEST.defaultBlockState()));
        require(trapped instanceof ChestRenderer, "the trapped chest lost vanilla's renderer: " + trapped);

        Identifier bits = name(client.getModelManager()
                .getBlockStateModelSet()
                .get(Blocks.CHEST.defaultBlockState())
                .particleMaterial()
                .sprite());
        require(bits.getNamespace().equals(DeepCharter.MOD_ID), "a broken chest sheds " + bits);

        ItemStackRenderState item = new ItemStackRenderState();
        client.getItemModelResolver()
                .updateForTopItem(
                        item,
                        new ItemStack(Items.CHEST),
                        ItemDisplayContext.GUI,
                        ClientLight.clientLevel(client),
                        null,
                        0);
        Material.Baked iconMaterial = Objects.requireNonNull(
                item.pickParticleMaterial(RandomSource.create(0)), "the chest item draws nothing");
        Identifier icon = name(iconMaterial.sprite());
        require(icon.getNamespace().equals(DeepCharter.MOD_ID), "the chest item draws " + icon + ", not the crate");
    }

    private static void expectTheScreens(Minecraft client) {
        for (String path : SCREENS) {
            Identifier id = Identifier.withDefaultNamespace(path);
            Resource resource =
                    client.getResourceManager().getResource(id).orElseThrow(() -> new AssertionError("no " + id));
            require(!resource.sourcePackId().equals("vanilla"), id + " is still vanilla's grey panel");
        }
    }
}
