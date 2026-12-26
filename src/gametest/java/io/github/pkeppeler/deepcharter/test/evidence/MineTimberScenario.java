package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerStructures;
import io.github.pkeppeler.deepcharter.layer.StructureKind;
import io.github.pkeppeler.deepcharter.layer.StructureSite;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestPacks;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "mine-timber" (#2443): the Company's timbering as the world generates it, in a gallery of the Upper
 * Levels and at the prop of a Prospector wreck's camp, and a beam and a post from close by, each by one level 12 lamp
 * with no night vision. Each place is shot first with vanilla's oak put back block for block, which is what stood there
 * before, then in each look.
 */
public class MineTimberScenario extends EvidenceScenario {
    /** The spacing cell of the sites shown: {@code WreckSiteScenario}'s, which is not the Prospector's own. */
    private static final int CELL = 3;

    private static final int LAMP = 12;
    private static final int LIT = 6;
    private static final int SETTLE_TICKS = 40;
    private static final BlockPos ROOM = new BlockPos(3000, LAYER_ROOM_Y, 3000);

    /** What stood where the Company's timber stands. */
    private static final Map<Block, Block> OAK = Map.of(
            SurfaceBlocks.SALVAGE_TIMBER, Blocks.OAK_PLANKS,
            SurfaceBlocks.TIMBER_BEAM, Blocks.OAK_LOG,
            SurfaceBlocks.TIMBER_POST, Blocks.OAK_FENCE);

    private static final List<TextureTestWorld.Variant> LOOKS = List.of(
            new TextureTestWorld.Variant("a-squared", null),
            new TextureTestWorld.Variant("b-strapped", TestPacks.TIMBER_STRAPPED),
            new TextureTestWorld.Variant("c-round", TestPacks.TIMBER_ROUND));

    /** One place: the layer, the box its timber lies in, the camera, and the cell the light is read in. */
    private record Place(String name, int layer, BlockPos from, BlockPos to, Vec3 eye, Vec3 target, BlockPos lit) {}

    @Override
    protected String name() {
        return "mine-timber";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        TextureTestWorld.open(context, shot -> screenshot(context, shot), world -> {
            world.settleLimit(300);
            List<Place> places = List.of(gallery(world), wreck(world), closeUp(world));
            places.forEach(place -> swap(world, place, true));
            places.forEach(place -> shoot(context, world, place, "oak"));
            places.forEach(place -> swap(world, place, false));
            world.eachVariant(LOOKS, look -> places.forEach(place -> shoot(context, world, place, look)));
            frame(context);
        });
    }

    private static void shoot(ClientGameTestContext context, TextureTestWorld world, Place place, String look) {
        world.view(place.layer(), place.eye(), place.target(), SETTLE_TICKS);
        world.still(place.name() + "-" + look);
        int light = context.computeOnClient(
                client -> Objects.requireNonNull(client.level).getBrightness(LightLayer.BLOCK, place.lit()));
        ClientChecks.require(light >= LIT, "the lamp lights the " + place.name() + ", block light " + light);
    }

    /** Puts oak where the Company's timber stands, or the timber back, with no neighbour told, as worldgen sets it. */
    private static void swap(TextureTestWorld world, Place place, boolean toOak) {
        int changed = world.<Integer>serverGet(server -> {
            ServerLevel level = TestLayers.level(server, place.layer());
            int count = 0;
            for (BlockPos pos : BlockPos.betweenClosed(place.from(), place.to())) {
                BlockState state = level.getBlockState(pos);
                for (Map.Entry<Block, Block> pair : OAK.entrySet()) {
                    Block from = toOak ? pair.getKey() : pair.getValue();
                    Block to = toOak ? pair.getValue() : pair.getKey();
                    if (state.is(from)) {
                        level.setBlock(
                                pos, to.withPropertiesOf(state), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                        count++;
                    }
                }
            }
            return count;
        });
        ClientChecks.require(changed > 0, "timber to swap at the " + place.name());
    }

    /** Between the first sets of a gallery, looking along it from the end a player finds the quota board at. */
    private static Place gallery(TextureTestWorld world) {
        StructureSite site = site(world, StructureKind.GALLERY);
        light(world, site, -9, 1, 0);
        return place("gallery", site, at(site, -11, 1.7, 0.6), at(site, 0, 1.6, -0.1), at(site, -7, 1, 0));
    }

    /** The prop, the plank at its foot and the foreman's notice, from the middle of the camp. */
    private static Place wreck(TextureTestWorld world) {
        StructureSite site = site(world, StructureKind.WRECK);
        light(world, site, -4, 2, -4);
        return place("wreck", site, at(site, -2.4, 2, -3), at(site, -5.6, 1.6, -6), at(site, -5, 2, -5));
    }

    private static Place place(String name, StructureSite site, Vec3 eye, Vec3 target, Vec3 lit) {
        BoundingBox box = site.bounds();
        return new Place(
                name,
                site.kind().layer(),
                new BlockPos(box.minX(), box.minY(), box.minZ()),
                new BlockPos(box.maxX(), box.maxY(), box.maxZ()),
                eye,
                target,
                BlockPos.containing(lit));
    }

    private static void light(TextureTestWorld world, StructureSite site, int u, int y, int v) {
        world.serverDo(server -> TestLayers.level(server, site.kind().layer())
                .setBlock(
                        BlockPos.containing(at(site, u, y, v)),
                        TextureTestWorld.lamp(LAMP),
                        Block.UPDATE_ALL));
    }

    private static StructureSite site(TextureTestWorld world, StructureKind kind) {
        return world.serverGet(server -> {
            ServerLevel level = TestLayers.level(server, kind.layer());
            LayerChain.Band band = TestLayers.band(level, kind.layer());
            BlockPos conduit = Colony.anchor(server, ColonyAnchor.CONDUIT)
                    .orElseThrow(() -> new AssertionError("the colony was not built when the world started"));
            StructureSite site =
                    StructureSite.in(level.getSeed(), kind, band.minY(), band.height(), CELL, CELL, conduit);
            if (LayerStructures.prospector(level).filter(site::equals).isPresent()) {
                throw new AssertionError("cell " + CELL + " is the Prospector's own site");
            }
            BoundingBox box = site.bounds();
            for (int x = (box.minX() >> 4) - 1; x <= (box.maxX() >> 4) + 1; x++) {
                for (int z = (box.minZ() >> 4) - 1; z <= (box.maxZ() >> 4) + 1; z++) {
                    level.getChunk(x, z, ChunkStatus.FULL);
                }
            }
            return site;
        });
    }

    /**
     * A room in layer 1 with a beam and a post under a cap of boards, and one more beam lying with its cut end to the
     * camera.
     */
    private static Place closeUp(TextureTestWorld world) {
        world.serverDo(server -> {
            ServerLevel level = TestLayers.level(server, 1);
            TextureTestWorld.loadChunks(level, ROOM, 2);
            RoomCarver.carve(level, ROOM.offset(-3, 0, -4), ROOM.offset(3, 3, 2), Blocks.AIR.defaultBlockState());
            for (int y = 0; y < 3; y++) {
                level.setBlock(ROOM.offset(-1, y, 1), SurfaceBlocks.TIMBER_BEAM.defaultBlockState(), Block.UPDATE_ALL);
                level.setBlock(ROOM.offset(1, y, 1), SurfaceBlocks.TIMBER_POST.defaultBlockState(), Block.UPDATE_ALL);
            }
            for (int x = -2; x <= 2; x++) {
                level.setBlock(
                        ROOM.offset(x, 3, 1), SurfaceBlocks.SALVAGE_TIMBER.defaultBlockState(), Block.UPDATE_ALL);
            }
            level.setBlock(
                    ROOM.offset(0, 0, 1),
                    SurfaceBlocks.TIMBER_BEAM
                            .defaultBlockState()
                            .setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z),
                    Block.UPDATE_ALL);
            level.setBlock(ROOM.offset(0, 2, -2), TextureTestWorld.lamp(LAMP), Block.UPDATE_ALL);
        });
        Vec3 middle = Vec3.atLowerCornerOf(ROOM);
        return new Place(
                "close",
                1,
                ROOM.offset(-3, 0, 0),
                ROOM.offset(3, 3, 2),
                middle.add(0.5, 2.1, -1.9),
                middle.add(0.5, 1.75, 1.5),
                ROOM.offset(0, 1, 0));
    }
}
