package io.github.pkeppeler.deepcharter.client.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.ZoneLook;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import org.jspecify.annotations.Nullable;

/**
 * A model of something in the rock of layer 5 or 6, drawn with the rock of one zone (#2563): each face that shows a
 * texture of the home rock, {@code block/<rock>_<n>} or {@code block/<rock>_end_<n>}, shows the same part of that
 * zone's, {@code block/<rock>_<zone>_<n>}, and the rest is as it was. So the blocks that can sit in the rock need no models
 * of their own for each zone, and a pack that draws a zone's rock again draws it under every ore.
 */
final class RockDress implements BlockStateModel {
    /** The rock's sides, and its tops and bottoms. */
    private static final int SIDES = 10;

    private static final int ENDS = 4;

    private final BlockStateModel worn;
    private final Map<Identifier, Material.Baked> rock = new HashMap<>();
    /** Each part of {@link #worn} dressed; sections are built on many threads. */
    private final Map<BlockStateModelPart, BlockStateModelPart> dressed = new ConcurrentHashMap<>();

    RockDress(BlockStateModel worn, Block of, ZoneLook look, ModelBaker baker) {
        this.worn = worn;
        String home = "block/" + BuiltInRegistries.BLOCK.getKey(of).getPath() + "_";
        String zone = home + look.name().toLowerCase(Locale.ROOT) + "_";
        for (int i = 0; i < SIDES + ENDS; i++) {
            String name = i < SIDES ? String.valueOf(i) : "end_" + (i - SIDES);
            rock.put(id(home + name), baker.materials().get(new Material(id(zone + name)), () -> zone + name));
        }
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    @Override
    public void collectParts(RandomSource random, List<BlockStateModelPart> parts) {
        List<BlockStateModelPart> plain = new ArrayList<>();
        worn.collectParts(random, plain);
        for (BlockStateModelPart part : plain) {
            parts.add(dressed.computeIfAbsent(part, this::dress));
        }
    }

    @Override
    public Material.Baked particleMaterial() {
        return dress(worn.particleMaterial());
    }

    @Override
    public int materialFlags() {
        return worn.materialFlags();
    }

    private Material.Baked dress(Material.Baked material) {
        return rock.getOrDefault(material.sprite().contents().name(), material);
    }

    private BlockStateModelPart dress(BlockStateModelPart part) {
        Map<@Nullable Direction, List<BakedQuad>> quads = new HashMap<>();
        for (Direction side : Direction.values()) {
            quads.put(side, part.getQuads(side).stream().map(this::dress).toList());
        }
        quads.put(null, part.getQuads(null).stream().map(this::dress).toList());
        return new Dressed(quads, part.useAmbientOcclusion(), dress(part.particleMaterial()), part.materialFlags());
    }

    private BakedQuad dress(BakedQuad quad) {
        BakedQuad.MaterialInfo info = quad.materialInfo();
        TextureAtlasSprite from = info.sprite();
        Material.Baked zone = rock.get(from.contents().name());
        if (zone == null) {
            return quad;
        }
        TextureAtlasSprite to = zone.sprite();
        return new BakedQuad(
                quad.position0(),
                quad.position1(),
                quad.position2(),
                quad.position3(),
                moved(quad.packedUV0(), from, to),
                moved(quad.packedUV1(), from, to),
                moved(quad.packedUV2(), from, to),
                moved(quad.packedUV3(), from, to),
                quad.direction(),
                new BakedQuad.MaterialInfo(
                        to,
                        info.layer(),
                        info.itemRenderType(),
                        info.itemGlintRenderType(),
                        info.itemGlintSpecialRenderType(),
                        info.tintIndex(),
                        info.shadeDirectionOverride(),
                        info.lightEmission()));
    }

    /** The place in {@code to} that {@code uv} is in {@code from}. */
    private static long moved(long uv, TextureAtlasSprite from, TextureAtlasSprite to) {
        float across = (UVPair.unpackU(uv) - from.getU0()) / (from.getU1() - from.getU0());
        float down = (UVPair.unpackV(uv) - from.getV0()) / (from.getV1() - from.getV0());
        return UVPair.pack(to.getU(across), to.getV(down));
    }

    private record Dressed(
            Map<@Nullable Direction, List<BakedQuad>> quads,
            boolean useAmbientOcclusion,
            Material.Baked particleMaterial,
            int materialFlags)
            implements BlockStateModelPart {
        @Override
        public List<BakedQuad> getQuads(@Nullable Direction side) {
            return quads.getOrDefault(side, List.of());
        }
    }
}
