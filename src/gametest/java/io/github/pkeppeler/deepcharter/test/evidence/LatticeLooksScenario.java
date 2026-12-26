package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.OreBlock;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HullPaint;
import io.github.pkeppeler.deepcharter.pod.PodCoat;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientPacks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestPacks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Evidence scenario "lattice-looks" (#2563): the looks of layer 5's rock and crystal that the user picks from, each in
 * the same place of each zone of a world as it generates, once with a lit pod and once by the crystal's own light.
 */
public class LatticeLooksScenario extends EvidenceScenario {
    private static final int LAYER = 5;
    private static final int COLUMN = 1000;
    private static final int CHUNKS = 5;
    private static final double EYE = 1.62;
    private static final int RENDER_DISTANCE = 8;
    /** How far ahead of the camera the pod stands. */
    private static final double POD_AHEAD = 7;

    private static final Map<String, String> LOOKS = new LinkedHashMap<>();

    static {
        LOOKS.put("frost", TestPacks.LATTICE_LOOK_FROST);
        LOOKS.put("nerve", TestPacks.LATTICE_LOOK_NERVE);
        LOOKS.put("glass", TestPacks.LATTICE_LOOK_GLASS);
    }

    private record Spot(String zone, Vec3 eye, Vec3 ahead) {}

    @Override
    protected String name() {
        return "lattice-looks";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        ClientChecks.withHudHidden(context, () -> {
            try (TestSingleplayerContext world = context.worldBuilder()
                    .setUseConsistentSettings(false)
                    .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                    .create()) {
                ClientWait.until(context, "the world", client -> client.player != null && client.level != null);
                EvidenceWorld.pin(context, world);
                EvidencePins.lightFlickerOff = true;
                EvidencePins.vignetteHidden = true;
                EvidencePins.handsHidden = true;
                ClientChecks.withRenderDistance(context, RENDER_DISTANCE, () -> shoot(context, world));
            } finally {
                EvidencePins.reset();
            }
        });
    }

    private void shoot(ClientGameTestContext context, TestSingleplayerContext world) {
        CharterId charter = world.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server);
            player.setGameMode(GameType.CREATIVE);
            player.getInventory().clearContent();
            player.getAbilities().mayfly = true;
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            player.setPermanentlyInvulnerable(true);
            Charters.found(server, player.getUUID(), "Lattice Looks Co.");
            return Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
        });
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        List<Spot> spots = world.getServer().computeOnServer(LatticeLooksScenario::spots);
        Spot wall = world.getServer().computeOnServer(LatticeLooksScenario::oreWall);
        for (Map.Entry<String, String> look : LOOKS.entrySet()) {
            // Back to the surface before the packs change: see LayerConceptsWorld.park.
            ClientPacks.enable(context, look.getValue());
            try {
                for (Spot spot : spots) {
                    still(context, world, charter, look.getKey(), spot);
                }
                world.getServer().runOnServer(server -> tint(server, look.getKey(), wall));
                view(context, world, wall);
                shootSettled(context, look.getKey() + "-ores-by-lamp", wall.eye());
            } finally {
                ClientPacks.disable(context, look.getValue());
            }
        }
        ClientPacks.enable(context, TestPacks.LATTICE_LOOK_FROST);
        try {
            world.getServer().runOnServer(server -> {
                tint(server, "frost", wall);
                besideIce(TestLayers.level(server, LAYER), wall);
            });
            view(context, world, wall);
            shootSettled(context, "frost-beside-ice-by-lamp", wall.eye());
        } finally {
            ClientPacks.disable(context, TestPacks.LATTICE_LOOK_FROST);
        }
    }

    private void still(
            ClientGameTestContext context, TestSingleplayerContext world, CharterId charter, String look, Spot spot) {
        world.getServer().runOnServer(server -> tint(server, look, spot));
        view(context, world, spot);
        String name = look + "-" + spot.zone().replace('_', '-');
        shootSettled(context, name + "-own-light", spot.eye());
        PodEntity pod = world.getServer().computeOnServer(server -> {
            ServerLevel level = TestLayers.level(server, LAYER);
            PodEntity badger = TestEntities.create(PodRegistry.BADGER, level);
            badger.setPos(podAt(spot));
            badger.setYRot((float) (Mth.atan2(-spot.ahead().x, spot.ahead().z) * Mth.RAD_TO_DEG));
            stand(level, spot, Blocks.BARRIER);
            level.addFreshEntity(badger);
            PodComponents.register(badger, charter);
            PodCoat.paint(badger, HullPaint.RUST);
            PodComponents.install(badger, ComponentItems.mint(server, ComponentTrack.LIGHTS, 4, charter));
            return badger;
        });
        // tick-wait: the lights part sets its light block and the beam reaches full length over the pod's next ticks
        context.waitTicks(60);
        shootSettled(context, name + "-pod-lamp", spot.eye());
        world.getServer().runOnServer(server -> {
            pod.discard();
            stand(TestLayers.level(server, LAYER), spot, Blocks.AIR);
        });
        // tick-wait: the pod's light block goes on a tick of its own after the pod
        context.waitTicks(20);
    }

    private void shootSettled(ClientGameTestContext context, String name, Vec3 eye) {
        ClientWait.until(context, "the world drawn for " + name, ClientWait::isWorldDrawn);
        // tick-wait: a light resend redraws sections that already count as drawn
        context.waitTicks(40);
        ClientWait.until(context, "the world drawn again for " + name, ClientWait::isWorldDrawn);
        ClientWait.until(
                context,
                "the camera still at " + eye,
                client -> ClientSession.player(client).distanceToSqr(eye.add(0, -EYE, 0)) < 0.01);
        screenshot(context, name);
        frame(context);
    }

    /** The unseen floor the pod stands on in open air: {@code block} in the open cells right under it. */
    private static void stand(ServerLevel level, Spot spot, Block block) {
        BlockPos under = BlockPos.containing(podAt(spot)).below();
        for (BlockPos pos : BlockPos.betweenClosed(under.offset(-2, 0, -2), under.offset(2, 0, 2))) {
            if (level.getBlockState(pos).isAir() || level.getBlockState(pos).is(Blocks.BARRIER)) {
                level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    private static Vec3 podAt(Spot spot) {
        Vec3 at = spot.eye().add(spot.ahead().scale(POD_AHEAD)).add(0, -2.6, 0);
        return new Vec3(at.x, Math.floor(at.y), at.z);
    }

    private void view(ClientGameTestContext context, TestSingleplayerContext world, Spot spot) {
        Aim aim = Aim.from(spot.eye(), spot.eye().add(spot.ahead().scale(20)));
        world.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            // A teleport onto the ground ends a flight, so each view starts one again.
            player.setNoGravity(true);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            player.teleportTo(
                    TestLayers.level(server, LAYER),
                    spot.eye().x,
                    spot.eye().y - EYE,
                    spot.eye().z,
                    Set.of(),
                    aim.yaw(),
                    aim.pitch(),
                    true);
        });
        ClientWait.until(
                context,
                "the camera at " + spot.eye(),
                client -> ClientSession.player(client).distanceToSqr(spot.eye().add(0, -EYE, 0)) < 0.01);
        ClientWait.arrived(context, world.getServer());
        context.waitTicks(40);
    }

    /** Puts the look's own biome, which differs from the zone's in the tint of block light alone, round the spot. */
    private static void tint(MinecraftServer server, String look, Spot spot) {
        ServerLevel level = TestLayers.level(server, LAYER);
        BlockPos at = BlockPos.containing(spot.eye());
        for (int x = -32; x < 32; x += 16) {
            for (int z = -32; z < 32; z += 16) {
                BlockPos low = at.offset(x, -24, z);
                server.getCommands()
                        .performPrefixedCommand(
                                server.createCommandSourceStack()
                                        .withLevel(level)
                                        .withSuppressedOutput(),
                                "fillbiome %d %d %d %d %d %d deepcharter-test:lattice_%s_%s"
                                        .formatted(
                                                low.getX(),
                                                low.getY(),
                                                low.getZ(),
                                                low.getX() + 15,
                                                low.getY() + 48,
                                                low.getZ() + 15,
                                                look,
                                                spot.zone()));
            }
        }
    }

    private static List<Spot> spots(MinecraftServer server) {
        ServerLevel level = TestLayers.level(server, LAYER);
        for (int dx = -CHUNKS; dx <= CHUNKS; dx++) {
            for (int dz = -CHUNKS; dz <= CHUNKS; dz++) {
                level.getChunk((COLUMN >> 4) + dx, (COLUMN >> 4) + dz);
            }
        }
        LayerChain.Band band = TestLayers.band(level, LAYER);
        List<Spot> spots = new ArrayList<>();
        for (int zone = 0; zone < Zones.count(LAYER); zone++) {
            spots.add(best(level, band, zone));
        }
        return spots;
    }

    /** The view of a zone that shows the most crystal at the most distances, with room for a pod in it. */
    private static Spot best(ServerLevel level, LayerChain.Band band, int zone) {
        Zones.Span rows = Zones.span(band, zone);
        String name = Zones.of(LAYER, band.minY(), band.height(), rows.low())
                .orElseThrow()
                .id()
                .getPath();
        int reach = CHUNKS * 16 - 24;
        double most = -1;
        Spot best = null;
        int step = zone == 1 ? 8 : 4;
        for (int x = COLUMN - reach; x <= COLUMN + reach; x += step) {
            for (int z = COLUMN - reach; z <= COLUMN + reach; z += step) {
                // A hall is seen from the middle of its height, a well from its upper half.
                int from = zone == 1 ? rows.low() + 26 : zone == 2 ? rows.low() + 44 : rows.low() + 8;
                for (int y = from; y <= Math.min(rows.high() - 6, from + (zone == 1 ? 20 : 60)); y += step) {
                    BlockPos cell = new BlockPos(x, y, z);
                    if (!level.getBlockState(cell).isAir()) {
                        continue;
                    }
                    for (int turn = 0; turn < 8; turn++) {
                        double yaw = turn * Math.PI / 4;
                        double drop = zone == 2 ? -0.45 : -0.12;
                        Vec3 ahead = new Vec3(Math.sin(yaw), drop, Math.cos(yaw)).normalize();
                        Spot spot = new Spot(name, Vec3.atCenterOf(cell), ahead);
                        AABB pod = AABB.ofSize(podAt(spot).add(0, 1.6, 0), 4.6, 3.6, 4.6);
                        if (!level.noCollision(pod)) {
                            continue;
                        }
                        double score = score(level, spot, zone);
                        if (score > most) {
                            most = score;
                            best = spot;
                        }
                    }
                }
            }
        }
        if (best == null) {
            throw new AssertionError("no view with room for a pod in " + name);
        }
        return best;
    }

    private static double score(ServerLevel level, Spot spot, int zone) {
        double score = 0;
        Vec3 side = spot.ahead().cross(new Vec3(0, 1, 0)).normalize();
        Vec3 up = side.cross(spot.ahead());
        for (int h = -4; h <= 4; h++) {
            for (int v = -2; v <= 2; v++) {
                Vec3 ray = spot.ahead().add(side.scale(h * 0.22)).add(up.scale(v * 0.24));
                BlockHitResult hit = level.clip(new ClipContext(
                        spot.eye(),
                        spot.eye().add(ray.scale(64)),
                        ClipContext.Block.OUTLINE,
                        ClipContext.Fluid.NONE,
                        CollisionContext.empty()));
                double far = hit.getLocation().distanceTo(spot.eye());
                if (far < 5) {
                    return -1;
                }
                score += Math.min(far, zone == 0 ? 20 : 48) / 48;
                BlockState state = hit.getType() == HitResult.Type.MISS
                        ? Blocks.AIR.defaultBlockState()
                        : level.getBlockState(hit.getBlockPos());
                if (state.is(LayerBlocks.CRYSTAL_THREAD)) {
                    score += zone == 1 ? 1 : 2.5;
                } else if (state.is(LayerBlocks.LATTICE_CRYSTAL) || state.is(LayerBlocks.CRYSTAL_CLUSTER)) {
                    score += far > 6 ? 2 : 0.4;
                }
            }
        }
        return score;
    }

    /**
     * A wall of the Switchboard with Emerald and Ruby set in it among crystal, and a pod's light block at the eye: the
     * generated wall holds both, but seldom in one view.
     */
    private static Spot oreWall(MinecraftServer server) {
        ServerLevel level = TestLayers.level(server, LAYER);
        Zones.Span rows = Zones.span(TestLayers.band(level, LAYER), 2);
        int reach = CHUNKS * 16 - 24;
        for (int y = rows.low() + 20; y <= rows.high() - 20; y++) {
            for (int x = COLUMN - reach; x <= COLUMN + reach; x++) {
                for (int z = COLUMN - reach; z <= COLUMN + reach; z++) {
                    BlockPos eye = new BlockPos(x, y, z);
                    for (Direction into : Direction.Plane.HORIZONTAL) {
                        if (wallAhead(level, eye, into)) {
                            dress(level, eye.relative(into, WALL), into);
                            level.setBlockAndUpdate(eye, Blocks.LIGHT.defaultBlockState());
                            return new Spot(
                                    "switchboard", Vec3.atCenterOf(eye), Vec3.atLowerCornerOf(into.getUnitVec3i()));
                        }
                    }
                }
            }
        }
        throw new AssertionError("no flat wall in the Switchboard");
    }

    /** Blocks from the eye to the wall of ores. */
    private static final int WALL = 5;

    private static boolean wallAhead(ServerLevel level, BlockPos eye, Direction into) {
        for (int across = -4; across <= 4; across++) {
            for (int up = -2; up <= 2; up++) {
                BlockPos at = eye.relative(into.getClockWise(), across).above(up);
                if (!level.getBlockState(at.relative(into, WALL)).is(LayerBlocks.GROUND)
                        || !level.getBlockState(at.relative(into, WALL - 1)).isAir()
                        || !level.getBlockState(at.relative(into, 1)).isAir()) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void dress(ServerLevel level, BlockPos middle, Direction into) {
        String[] rows = {"..r..c.e.", ".e.cc..r.", "...ccr...", "r..c..e.c", ".e...r..."};
        for (int up = 0; up < rows.length; up++) {
            for (int across = 0; across < rows[up].length(); across++) {
                BlockPos at = middle.relative(into.getClockWise(), across - 4).above(2 - up);
                BlockState rock = level.getBlockState(at);
                switch (rows[up].charAt(across)) {
                    case 'e' -> level.setBlockAndUpdate(at, ((OreBlock) OreRegistry.block(OreType.EMERALD)).in(rock));
                    case 'r' -> level.setBlockAndUpdate(at, ((OreBlock) OreRegistry.block(OreType.RUBY)).in(rock));
                    case 'c' -> {
                        level.setBlockAndUpdate(at, LayerBlocks.LATTICE_CRYSTAL.defaultBlockState());
                        if (across % 2 == 1) {
                            level.setBlockAndUpdate(
                                    at.relative(into.getOpposite()),
                                    LayerBlocks.CRYSTAL_CLUSTER
                                            .defaultBlockState()
                                            .setValue(AmethystClusterBlock.FACING, into.getOpposite()));
                        }
                    }
                    default -> {}
                }
            }
        }
    }

    /** Two by two of each in the wall of ores, left to right: ice, packed ice, blue ice and the crystal. */
    private static void besideIce(ServerLevel level, Spot wall) {
        Direction into = Direction.getApproximateNearest(wall.ahead());
        BlockPos middle = BlockPos.containing(wall.eye()).relative(into, WALL);
        List<Block> row = List.of(Blocks.ICE, Blocks.PACKED_ICE, Blocks.BLUE_ICE, LayerBlocks.LATTICE_CRYSTAL);
        for (int across = -4; across <= 4; across++) {
            for (int up = -2; up <= 2; up++) {
                BlockPos at = middle.relative(into.getClockWise(), across).above(up);
                boolean set = (up == 0 || up == 1) && across < 4;
                Block block = set ? row.get((across + 4) / 2) : LayerBlocks.HORNFELS;
                level.setBlockAndUpdate(at.relative(into.getOpposite()), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(at, block.defaultBlockState());
            }
        }
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
