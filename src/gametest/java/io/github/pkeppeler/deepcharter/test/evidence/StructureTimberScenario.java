package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerStructures;
import io.github.pkeppeler.deepcharter.layer.StructureKind;
import io.github.pkeppeler.deepcharter.layer.StructureSite;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.Locale;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "structure-timber" (#2443): the timbering of every structure of layers 1 and 2 as the world
 * generates it, with a post and a beam from close by, each from a fixed place in the structure's own axes by one
 * level 12 lamp, with no night vision. It names no block of the timbering, so the same file shoots the oak on a
 * checkout from before the change.
 */
public class StructureTimberScenario extends EvidenceScenario {
    /** The spacing cell of the sites shown, which is not the Prospector's own. */
    private static final int CELL = 3;

    private static final int LAMP = 12;
    private static final int LIT = 6;
    private static final int SETTLE_TICKS = 40;

    /** A row of a shaft that has a timber collar: the first is at 3, and one comes every 8. */
    private static final int COLLAR = 3;

    @Override
    protected String name() {
        return "structure-timber";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        TextureTestWorld.open(context, shot -> screenshot(context, shot), world -> {
            world.settleLimit(300);
            for (StructureKind kind : StructureKind.values()) {
                StructureSite site = site(world, kind, false);
                String shot = kind.name().toLowerCase(Locale.ROOT).replace('_', '-');
                int top = site.height();
                switch (kind) {
                    case TOPSOIL_SHAFT, BENCHES_SHAFT, DEEP_SHAFT ->
                        shoot(
                                context,
                                world,
                                site,
                                shot,
                                at(site, 0.9, COLLAR - 0.9, 0.9),
                                at(site, -2, COLLAR + 0.6, -1),
                                at(site, 0, COLLAR - 1, 0));
                    case GALLERY -> {
                        Vec3 lamp = at(site, -9, 1, 0);
                        shoot(context, world, site, shot, at(site, -11, 1.7, 0.6), at(site, 0, 1.6, -0.1), lamp);
                        shoot(context, world, site, "post-close", at(site, -9.3, 1.8, 0), at(site, -8, 1.9, 1), lamp);
                    }
                    case PUNCH_CLOCK ->
                        shoot(
                                context,
                                world,
                                site,
                                shot,
                                at(site, 2.4, 2, 1.8),
                                at(site, 5, 0.8, 0),
                                at(site, 4, 2, 1));
                    case RAILS -> {
                        Vec3 lamp = at(site, -26, 2, 0);
                        shoot(context, world, site, shot, at(site, -28.5, 1.7, 0.8), at(site, -20, 1.7, -0.3), lamp);
                        shoot(context, world, site, "beam-close", at(site, -26, 1.8, 0.2), at(site, -24, 1.7, 2), lamp);
                    }
                    case KELLS_SHAFT ->
                        shoot(
                                context,
                                world,
                                site,
                                shot,
                                at(site, 0.2, top - 4.5, 0.2),
                                at(site, -1.6, top - 9, -1.4),
                                at(site, -1, top - 6, 0));
                    case WRECK -> {
                        shoot(
                                context,
                                world,
                                site,
                                shot,
                                at(site, -2.4, 2, -3),
                                at(site, -5.6, 1.6, -6),
                                at(site, -4, 2, -5));
                        StructureSite famous = site(world, kind, true);
                        shoot(
                                context,
                                world,
                                famous,
                                "wreck-of-prospector-0002",
                                at(famous, 1.8, 2.2, 7),
                                at(famous, 0, 0.6, 4),
                                at(famous, 1, 2, 6));
                    }
                }
            }
            frame(context);
        });
    }

    private static void shoot(
            ClientGameTestContext context,
            TextureTestWorld world,
            StructureSite site,
            String shot,
            Vec3 eye,
            Vec3 target,
            Vec3 lamp) {
        BlockPos hung = BlockPos.containing(lamp);
        int layer = site.kind().layer();
        world.view(layer, eye, target, SETTLE_TICKS);
        BlockPos seen = BlockPos.containing(eye);
        // The lamp is hung once the client has the chunk: in a chunk sent before its light is computed it stays dark.
        ClientWait.until(
                context,
                "the chunk of the " + shot,
                client -> Objects.requireNonNull(client.level)
                        .getChunkSource()
                        .hasChunk(seen.getX() >> 4, seen.getZ() >> 4));
        world.serverDo(server ->
                TestLayers.level(server, layer).setBlock(hung, TextureTestWorld.lamp(LAMP), Block.UPDATE_ALL));
        ClientWait.until(
                context,
                "the lamp's light on the " + shot,
                client -> Objects.requireNonNull(client.level).getBrightness(LightLayer.BLOCK, seen) >= LIT);
        world.still(shot);
        DeepCharter.LOGGER.info("[structure-timber] {} {} bounds {}", shot, site, site.bounds());
    }

    private static StructureSite site(TextureTestWorld world, StructureKind kind, boolean famous) {
        return world.serverGet(server -> {
            ServerLevel level = TestLayers.level(server, kind.layer());
            LayerChain.Band band = TestLayers.band(level, kind.layer());
            BlockPos conduit = Colony.anchor(server, ColonyAnchor.CONDUIT)
                    .orElseThrow(() -> new AssertionError("the colony was not built when the world started"));
            StructureSite prospector = LayerStructures.prospector(TestLayers.level(server, StructureKind.WRECK.layer()))
                    .orElseThrow(() -> new AssertionError("no site of PROSPECTOR-0002"));
            StructureSite site = famous
                    ? prospector
                    : StructureSite.in(level.getSeed(), kind, band.minY(), band.height(), CELL, CELL, conduit);
            if (!famous && site.equals(prospector)) {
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
}
