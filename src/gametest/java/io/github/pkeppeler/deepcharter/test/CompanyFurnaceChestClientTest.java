package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.colony.SupplyCrateRenderer;
import io.github.pkeppeler.deepcharter.client.colony.SupplyCrateRenderer.Look;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.EnumMap;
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
import net.minecraft.client.renderer.blockentity.state.ChestRenderState.ChestMaterialType;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.WeatheringCopper.WeatherState;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.TrappedChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

/**
 * * The Company furnaces, chests, barrel and workstations as the client loads them (#1421, #1835, #1836, #1837, #1843,
 * ADR 0134). The vanilla furnace, smoker and blast furnace draw the firebox, kiln and boiler, each its own, from the
 * mod's own textures in every state, each fire glowing only while it burns; the vanilla chest, the trapped chest and
 * the copper chests draw a look of the supply crate through the mod's renderer, each look its own art, and only the
 * ender chest keeps vanilla's; each chest's item and breaking bits are its crate's; the barrel draws the Company drum,
 * shut and open; and the furnace, smoker, blast furnace and chest screens draw on the mod's panels, not vanilla's grey
 * ones, each furnace on a panel of its own. The crafting table, smithing table and each anvil stage draw the workbench,
 * the press and the cast anvil worn to that stage, block and item, from the mod's own art, and their screens and
 * sprites are the mod's, and the armour stand the smithing screen shows is the mod's, entity and item. Each half of a
 * double chest draws a half of one long crate (#1842) whose open side, turned to the chest's facing, meets its partner.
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
            "textures/gui/sprites/container/blast_furnace/burn_progress.png",
            "textures/gui/container/crafting_table.png",
            "textures/gui/container/smithing.png",
            "textures/gui/container/anvil.png",
            "textures/gui/sprites/container/anvil/text_field.png",
            "textures/gui/sprites/container/anvil/text_field_disabled.png",
            "textures/gui/sprites/container/anvil/error.png",
            "textures/gui/sprites/container/smithing/error.png",
            "textures/gui/sprites/container/slot/smithing_template_armor_trim.png",
            "textures/gui/sprites/container/slot/smithing_template_netherite_upgrade.png",
            "textures/gui/sprites/container/slot/sword.png",
            "textures/gui/sprites/container/slot/ingot.png",
            "textures/gui/sprites/container/slot/diamond.png",
            "textures/entity/armorstand/armorstand.png");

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

    /**
     * Each workstation and the start of the texture names only its own Company model draws: the workbench's top and
     * edge, the press's parts, and each anvil stage's own worn face, side and body, so a stage that points at another's
     * model fails.
     */
    private static final Map<Block, String> WORKSTATIONS = Map.of(
            Blocks.CRAFTING_TABLE, "block/company_bench_",
            Blocks.SMITHING_TABLE, "block/company_press_",
            Blocks.ANVIL, "block/company_anvil_",
            Blocks.CHIPPED_ANVIL, "block/company_chipped_anvil_",
            Blocks.DAMAGED_ANVIL, "block/company_damaged_anvil_");

    /** Each copper weathering stage and the start of the texture names its crate's models give. */
    private static final Map<WeatherState, String> COPPER_ART = Map.of(
            WeatherState.UNAFFECTED, "block/copper_crate_",
            WeatherState.EXPOSED, "block/exposed_copper_crate_",
            WeatherState.WEATHERED, "block/weathered_copper_crate_",
            WeatherState.OXIDIZED, "block/oxidized_copper_crate_");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        context.runOnClient(CompanyFurnaceChestClientTest::expectTheFurnaces);
        context.runOnClient(CompanyFurnaceChestClientTest::expectTheBarrel);
        context.runOnClient(CompanyFurnaceChestClientTest::expectTheScreens);
        context.runOnClient(CompanyFurnaceChestClientTest::expectTheDoubleCrateHalves);
        context.runOnClient(CompanyFurnaceChestClientTest::expectEachLookItsOwnArt);
        context.runOnClient(CompanyFurnaceChestClientTest::expectEveryChestDrawsACrate);
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            context.waitTicks(1);
            context.runOnClient(CompanyFurnaceChestClientTest::expectTheCrate);
            context.runOnClient(CompanyFurnaceChestClientTest::expectTheWorkstations);
            context.runOnClient(CompanyFurnaceChestClientTest::expectTheArmorStandIcon);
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

    /** Every state of each workstation draws only the mod's art, and its own; so do its breaking bits and its item. */
    private static void expectTheWorkstations(Minecraft client) {
        BlockStateModelSet models = client.getModelManager().getBlockStateModelSet();
        WORKSTATIONS.forEach((block, own) -> {
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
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
                                .anyMatch(
                                        quad -> ownArt(name(quad.materialInfo().sprite()), own)),
                        state + " draws none of its own " + own + "* art: it points at another model");
            }
            Identifier bits = name(
                    models.get(block.defaultBlockState()).particleMaterial().sprite());
            require(ownArt(bits, own), "a broken " + block + " sheds " + bits + ", not its own " + own + "* art");
            ItemStackRenderState item = new ItemStackRenderState();
            client.getItemModelResolver()
                    .updateForTopItem(
                            item,
                            new ItemStack(block.asItem()),
                            ItemDisplayContext.GUI,
                            ClientLight.clientLevel(client),
                            null,
                            0);
            Material.Baked icon = Objects.requireNonNull(
                    item.pickParticleMaterial(RandomSource.create(0)), () -> block + " draws no item");
            require(
                    ownArt(name(icon.sprite()), own),
                    block.asItem() + " draws " + name(icon.sprite()) + ", not its own " + own + "* art");
        });
    }

    /**
     * The armour stand's item draws the mod's icon, not vanilla's wooden one; its entity texture is checked with the
     * screens.
     */
    private static void expectTheArmorStandIcon(Minecraft client) {
        ItemStackRenderState item = new ItemStackRenderState();
        client.getItemModelResolver()
                .updateForTopItem(
                        item,
                        new ItemStack(Items.ARMOR_STAND),
                        ItemDisplayContext.GUI,
                        ClientLight.clientLevel(client),
                        null,
                        0);
        Material.Baked icon = Objects.requireNonNull(
                item.pickParticleMaterial(RandomSource.create(0)), () -> "the armour stand draws no item");
        require(
                ownArt(name(icon.sprite()), "item/company_armor_stand"),
                "the armour stand's item draws " + name(icon.sprite()) + ", not the Company stand");
    }

    private static void expectTheCrate(Minecraft client) {
        BlockEntityRenderer<ChestBlockEntity, ?> chest = client.getBlockEntityRenderDispatcher()
                .getRenderer(new ChestBlockEntity(BlockPos.ZERO, Blocks.CHEST.defaultBlockState()));
        require(
                chest != null && chest.getClass().getPackageName().startsWith("io.github.pkeppeler.deepcharter"),
                "the chest is drawn by "
                        + (chest == null ? "nothing" : chest.getClass().getName())
                        + ", not the supply crate's renderer");
        Map<Block, String> blocks = new HashMap<>();
        blocks.put(Blocks.CHEST, "block/supply_crate_");
        blocks.put(Blocks.TRAPPED_CHEST, "block/trapped_crate_");
        Map<Item, String> items = new HashMap<>();
        items.put(Items.CHEST, "block/supply_crate_");
        items.put(Items.TRAPPED_CHEST, "block/trapped_crate_");
        COPPER_ART.forEach((stage, own) -> {
            blocks.put(Blocks.COPPER_CHEST.weathering().pick(stage), own);
            blocks.put(Blocks.COPPER_CHEST.waxed().pick(stage), own);
            items.put(Items.COPPER_CHEST.weathering().pick(stage), own);
            items.put(Items.COPPER_CHEST.waxed().pick(stage), own);
        });
        blocks.forEach((block, own) -> {
            Identifier bits = name(client.getModelManager()
                    .getBlockStateModelSet()
                    .get(block.defaultBlockState())
                    .particleMaterial()
                    .sprite());
            require(ownArt(bits, own), "a broken " + block + " sheds " + bits + ", not its own " + own + "* art");
        });

        items.forEach((stack, own) -> {
            ItemStackRenderState item = new ItemStackRenderState();
            client.getItemModelResolver()
                    .updateForTopItem(
                            item,
                            new ItemStack(stack),
                            ItemDisplayContext.GUI,
                            ClientLight.clientLevel(client),
                            null,
                            0);
            Material.Baked iconMaterial = Objects.requireNonNull(
                    item.pickParticleMaterial(RandomSource.create(0)), () -> stack + " draws nothing");
            Identifier icon = name(iconMaterial.sprite());
            require(ownArt(icon, own), stack + " draws " + icon + ", not its own " + own + "* crate");
        });
    }

    private static boolean ownArt(Identifier sprite, String own) {
        return sprite.getNamespace().equals(DeepCharter.MOD_ID)
                && sprite.getPath().startsWith(own);
    }

    /**
     * Pins which chests the crate's renderers draw, as the game registered them, so a later change cannot hand one back
     * to vanilla or give the trapped chest the plain crate unseen: through the chest's type every material but the
     * ender chest's draws a look of the crate, each copper stage its own, and through the trapped chest's type every
     * material, Christmas included, draws the hazard band.
     */
    private static void expectEveryChestDrawsACrate(Minecraft client) {
        SupplyCrateRenderer chest =
                crateRenderer(client, new ChestBlockEntity(BlockPos.ZERO, Blocks.CHEST.defaultBlockState()));
        SupplyCrateRenderer trapped = crateRenderer(
                client, new TrappedChestBlockEntity(BlockPos.ZERO, Blocks.TRAPPED_CHEST.defaultBlockState()));
        Map<ChestMaterialType, @Nullable Look> expected = new EnumMap<>(ChestMaterialType.class);
        expected.put(ChestMaterialType.REGULAR, Look.CRATE);
        expected.put(ChestMaterialType.CHRISTMAS, Look.CRATE);
        expected.put(ChestMaterialType.TRAPPED, Look.TRAPPED);
        expected.put(ChestMaterialType.COPPER_UNAFFECTED, Look.COPPER);
        expected.put(ChestMaterialType.COPPER_EXPOSED, Look.EXPOSED_COPPER);
        expected.put(ChestMaterialType.COPPER_WEATHERED, Look.WEATHERED_COPPER);
        expected.put(ChestMaterialType.COPPER_OXIDIZED, Look.OXIDIZED_COPPER);
        expected.put(ChestMaterialType.ENDER_CHEST, null);
        for (ChestMaterialType material : ChestMaterialType.values()) {
            require(expected.containsKey(material), material + " is a new chest look: decide which crate it draws");
            Look drawn = chest.lookOf(material);
            require(drawn == expected.get(material), material + " draws " + drawn + ", not " + expected.get(material));
            Look trap = trapped.lookOf(material);
            require(trap == Look.TRAPPED, "a trapped chest of " + material + " draws " + trap);
        }
    }

    /** The crate's renderer the game registered for {@code entity}'s type, failing on any other renderer. */
    private static SupplyCrateRenderer crateRenderer(Minecraft client, ChestBlockEntity entity) {
        BlockEntityRenderer<ChestBlockEntity, ?> renderer =
                client.getBlockEntityRenderDispatcher().getRenderer(entity);
        if (renderer instanceof SupplyCrateRenderer crate) {
            return crate;
        }
        throw new AssertionError(entity.getType() + " is drawn by " + renderer + ", not the supply crate's renderer");
    }

    /**
     * Each look's body draws the textures only that look gives, single and double alike, so a child model that lost
     * its textures and fell back to the plain crate's fails.
     */
    private static void expectEachLookItsOwnArt(Minecraft client) {
        Map<Look, String> art = Map.of(
                Look.CRATE, "block/supply_crate_",
                Look.TRAPPED, "block/trapped_crate_",
                Look.COPPER, COPPER_ART.get(WeatherState.UNAFFECTED),
                Look.EXPOSED_COPPER, COPPER_ART.get(WeatherState.EXPOSED),
                Look.WEATHERED_COPPER, COPPER_ART.get(WeatherState.WEATHERED),
                Look.OXIDIZED_COPPER, COPPER_ART.get(WeatherState.OXIDIZED));
        for (Look look : Look.values()) {
            String own = Objects.requireNonNull(art.get(look), () -> look + " is a new look: name its art here");
            for (ChestType type : ChestType.values()) {
                BlockStateModel body = Objects.requireNonNull(
                        client.getModelManager().getModel(SupplyCrateRenderer.bodyOf(look, type)),
                        () -> look + " " + type + " is not loaded");
                require(
                        quads(body).stream()
                                .anyMatch(
                                        quad -> ownArt(name(quad.materialInfo().sprite()), own)),
                        look + " " + type + " draws none of its own " + own + "* art");
            }
        }
    }

    /** The barrel draws the Company drum from the mod's own textures, shut and open, its lid different open. */
    private static void expectTheBarrel(Minecraft client) {
        BlockStateModelSet models = client.getModelManager().getBlockStateModelSet();
        for (BlockState state : Blocks.BARREL.getStateDefinition().getPossibleStates()) {
            List<BakedQuad> quads = quads(models, state);
            require(!quads.isEmpty(), state + " draws nothing");
            String lid =
                    state.getValue(BarrelBlock.OPEN) ? "block/company_barrel_top_open" : "block/company_barrel_top";
            for (BakedQuad quad : quads) {
                require(
                        ownArt(name(quad.materialInfo().sprite()), "block/company_barrel_"),
                        state + " draws " + name(quad.materialInfo().sprite()) + ", not the Company drum");
            }
            require(
                    quads.stream()
                            .anyMatch(quad ->
                                    name(quad.materialInfo().sprite()).getPath().equals(lid)),
                    state + " draws no " + lid);
        }
    }

    /**
     * For each facing and each half of a double chest, the half's body is open on one side only, where it reaches the
     * block's edge, and the renderer's turn to that facing puts that side against the partner block vanilla joins it
     * to.
     */
    private static void expectTheDoubleCrateHalves(Minecraft client) {
        for (ChestType type : List.of(ChestType.LEFT, ChestType.RIGHT)) {
            BlockStateModel body = Objects.requireNonNull(
                    client.getModelManager().getModel(SupplyCrateRenderer.bodyOf(Look.CRATE, type)),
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
