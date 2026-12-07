package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.colony.SupplyCrateRenderer;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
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
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.TrappedChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import org.joml.Vector3f;

/**
 * The Company furnaces and chest as the client loads them (#1421, #1835, ADR 0134). The vanilla furnace, smoker and
 * blast furnace draw the firebox, kiln and boiler, each its own, from the mod's own textures in every state, each fire
 * glowing only while it burns; the vanilla chest draws the supply crate through the mod's renderer, while the trapped
 * chest keeps vanilla's; the chest item and the chest's breaking bits are the crate's; and the furnace, smoker, blast
 * furnace and chest screens draw on the mod's panels, not vanilla's grey ones, each furnace on a panel of its own. Each
 * half of a double chest draws a half of one long crate (#1842) whose open side, turned to the chest's facing, meets
 * its partner.
 */
public class CompanyFurnaceChestClientTest implements FabricClientGameTest {
    /** How near a vertex lies to the block's edge to count as on it: well under the crate's half-pixel castings. */
    private static final float EDGE = 0.01f;

    private static final List<String> SCREENS = List.of(
            "textures/gui/container/furnace.png",
            "textures/gui/container/smoker.png",
            "textures/gui/container/blast_furnace.png",
            "textures/gui/container/generic_54.png",
            "textures/gui/sprites/container/furnace/lit_progress.png",
            "textures/gui/sprites/container/furnace/burn_progress.png",
            "textures/gui/sprites/container/smoker/lit_progress.png",
            "textures/gui/sprites/container/smoker/burn_progress.png",
            "textures/gui/sprites/container/blast_furnace/lit_progress.png",
            "textures/gui/sprites/container/blast_furnace/burn_progress.png");

    /**
     * Each furnace and the start of the texture names only its own Company model draws, so a model that points at
     * another furnace's art fails; the kiln and boiler share the firebox's flue iron and brass, so these are the parts
     * each has alone.
     */
    private static final Map<Block, String> FURNACES = Map.of(
            Blocks.FURNACE, "block/company_furnace_",
            Blocks.SMOKER, "block/company_kiln_",
            Blocks.BLAST_FURNACE, "block/company_boiler_");

    /** The three furnace panels, which share a layout but each its own enamel, so a copied panel fails. */
    private static final List<String> FURNACE_PANELS = List.of(
            "textures/gui/container/furnace.png",
            "textures/gui/container/smoker.png",
            "textures/gui/container/blast_furnace.png");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        context.runOnClient(CompanyFurnaceChestClientTest::expectTheFurnaces);
        context.runOnClient(CompanyFurnaceChestClientTest::expectTheScreens);
        context.runOnClient(CompanyFurnaceChestClientTest::expectTheDoubleCrateHalves);
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            context.waitTicks(1);
            context.runOnClient(CompanyFurnaceChestClientTest::expectTheCrate);
        }
    }

    private static List<BakedQuad> quads(BlockStateModelSet models, BlockState state) {
        return quads(models.get(state));
    }

    private static List<BakedQuad> quads(BlockStateModel model) {
        List<BlockStateModelPart> parts = new ArrayList<>();
        model.collectParts(RandomSource.create(0), parts);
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

    private static void expectTheFurnaces(Minecraft client) {
        BlockStateModelSet models = client.getModelManager().getBlockStateModelSet();
        FURNACES.forEach((furnace, own) -> {
            for (BlockState state : furnace.getStateDefinition().getPossibleStates()) {
                List<BakedQuad> quads = quads(models, state);
                require(!quads.isEmpty(), state + " draws nothing");
                for (BakedQuad quad : quads) {
                    Identifier sprite = name(quad.materialInfo().sprite());
                    require(
                            sprite.getNamespace().equals(DeepCharter.MOD_ID),
                            state + " draws " + sprite + ", not the Company's own art");
                }
                require(
                        quads.stream()
                                .anyMatch(quad -> name(quad.materialInfo().sprite())
                                        .getPath()
                                        .startsWith(own)),
                        state + " draws none of its own " + own + "* art: it points at another model");
                boolean glows =
                        quads.stream().anyMatch(quad -> quad.materialInfo().lightEmission() > 0);
                boolean lit = state.getValue(AbstractFurnaceBlock.LIT);
                require(glows == lit, state + (lit ? " burns with a dark fire" : " glows while it is cold"));
            }
            Identifier particle = name(
                    models.get(furnace.defaultBlockState()).particleMaterial().sprite());
            require(
                    particle.getNamespace().equals(DeepCharter.MOD_ID)
                            && particle.getPath().startsWith(own),
                    "a broken " + furnace + " sheds " + particle + ", not its own " + own + "* art");
        });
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

    /**
     * For each facing and each half of a double chest, the half's body is open on one side only, where it reaches the
     * block's edge, and the renderer's turn to that facing puts that side against the partner block vanilla joins it
     * to.
     */
    private static void expectTheDoubleCrateHalves(Minecraft client) {
        for (ChestType type : List.of(ChestType.LEFT, ChestType.RIGHT)) {
            BlockStateModel body = Objects.requireNonNull(
                    client.getModelManager().getModel(SupplyCrateRenderer.bodyOf(type)),
                    () -> "the double crate's " + type + " half is not loaded");
            float minX = Float.MAX_VALUE;
            float maxX = -Float.MAX_VALUE;
            for (BakedQuad quad : quads(body)) {
                for (int i = 0; i < BakedQuad.VERTEX_COUNT; i++) {
                    minX = Math.min(minX, quad.position(i).x());
                    maxX = Math.max(maxX, quad.position(i).x());
                }
            }
            boolean east = maxX >= 1f - EDGE;
            boolean west = minX <= EDGE;
            require(
                    east != west,
                    type + " half reaches " + (east ? "both edges" : "neither edge") + ": " + minX + " to " + maxX);
            Vector3f open = new Vector3f(east ? 1f : 0f, 0.5f, 0.5f);
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                PoseStack pose = new PoseStack();
                SupplyCrateRenderer.turnToFacing(pose, facing);
                Vector3f turned = pose.last().pose().transformPosition(open, new Vector3f());
                Direction drawn = edge(turned);
                BlockState chest = Blocks.CHEST
                        .defaultBlockState()
                        .setValue(ChestBlock.FACING, facing)
                        .setValue(ChestBlock.TYPE, type);
                Direction partner = ChestBlock.getConnectedDirection(chest);
                require(
                        drawn == partner,
                        "a " + type + " half facing " + facing + " is open to the " + drawn + ", its partner is "
                                + partner);
            }
        }
    }

    /** The horizontal side of the block that {@code point}, on the block's edge at mid height, lies on. */
    private static Direction edge(Vector3f point) {
        if (point.x() <= EDGE) {
            return Direction.WEST;
        }
        if (point.x() >= 1f - EDGE) {
            return Direction.EAST;
        }
        return point.z() <= EDGE ? Direction.NORTH : Direction.SOUTH;
    }

    private static void expectTheScreens(Minecraft client) {
        for (String path : SCREENS) {
            Identifier id = Identifier.withDefaultNamespace(path);
            Resource resource =
                    client.getResourceManager().getResource(id).orElseThrow(() -> new AssertionError("no " + id));
            require(!resource.sourcePackId().equals("vanilla"), id + " is still vanilla's grey panel");
        }
        Map<ByteBuffer, String> drawnBy = new HashMap<>();
        for (String path : FURNACE_PANELS) {
            Identifier id = Identifier.withDefaultNamespace(path);
            String other = drawnBy.put(ByteBuffer.wrap(bytes(client, id)), path);
            require(other == null, path + " is the same image as " + other + ": each furnace has its own panel");
        }
    }

    private static byte[] bytes(Minecraft client, Identifier id) {
        try (InputStream in = client.getResourceManager().open(id)) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new AssertionError("cannot read " + id, e);
        }
    }
}
