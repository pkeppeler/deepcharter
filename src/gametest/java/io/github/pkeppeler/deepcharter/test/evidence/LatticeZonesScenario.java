package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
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
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Evidence scenario "lattice-zones" (#2563): each zone of layer 5 as the user picked it, from the cameras of the
 * pictures they picked from, in a world as it generates, by the crystal's own light and by a lit pod's. Then a
 * way down through all three, from the roof to the floor, the contact between each two zones, and every ore of each
 * zone in its own rock beside its crystal, by a pod's light.
 */
public class LatticeZonesScenario extends EvidenceScenario {
    private static final int LAYER = 5;
    private static final int COLUMN = 1000;
    private static final int CHUNKS = 5;
    private static final double EYE = 1.62;
    private static final int RENDER_DISTANCE = 8;
    /** How far ahead of the camera the pod stands. */
    private static final double POD_AHEAD = 7;

    private record Spot(String zone, Vec3 eye, Vec3 ahead) {}

    @Override
    protected String name() {
        return "lattice-zones";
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
            Charters.found(server, player.getUUID(), "Lattice Zones Co.");
            return Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
        });
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        for (Spot spot : world.getServer().computeOnServer(LatticeZonesScenario::spots)) {
            still(context, world, charter, spot);
        }
        descend(context, world);
        for (int zone = 0; zone < ORES.size(); zone++) {
            int at = zone;
            Spot wall = world.getServer().computeOnServer(server -> oreRoom(server, at));
            view(context, world, wall);
            shootSettled(context, dashed(wall.zone()) + "-ores-by-lamp", wall.eye());
        }
        for (int zone = 1; zone < ORES.size(); zone++) {
            int under = zone;
            Spot contact = world.getServer().computeOnServer(server -> contactRoom(server, under));
            view(context, world, contact);
            shootSettled(context, "contact-over-" + dashed(contact.zone()), contact.eye());
        }
    }

    /** Films the way down one column, a row a frame, the camera turning once round on the way. */
    private void descend(ClientGameTestContext context, TestSingleplayerContext world) {
        LayerChain.Band band = world.getServer().computeOnServer(server -> TestLayers.band(server, LAYER));
        int top = band.maxY() - LayerTuning.DEFAULT.crustThickness() - 2;
        int bottom = band.minY() + LayerTuning.DEFAULT.crustThickness() + 12;
        BlockPos column = world.getServer().computeOnServer(server -> shaft(server, bottom, top));
        view(context, world, new Spot("", Vec3.atCenterOf(column), new Vec3(0, -0.6, 1)));
        ClientWait.until(context, "the world drawn at the top", ClientWait::isWorldDrawn);
        for (int y = top; y >= bottom; y--) {
            double turn = 2 * Math.PI * (top - y) / (top - bottom);
            Vec3 eye = Vec3.atCenterOf(column.atY(y));
            Aim aim = Aim.from(eye, eye.add(Math.sin(turn), -0.6, Math.cos(turn)));
            world.getServer()
                    .runOnServer(server -> player(server)
                            .teleportTo(
                                    TestLayers.level(server, LAYER),
                                    eye.x,
                                    eye.y - EYE,
                                    eye.z,
                                    Set.of(),
                                    aim.yaw(),
                                    aim.pitch(),
                                    true));
            ClientWait.until(
                    context,
                    "the camera at " + eye,
                    client -> ClientSession.player(client).distanceToSqr(eye.add(0, -EYE, 0)) < 0.01);
            ClientWait.until(context, "the world drawn at row " + y, ClientWait::isWorldDrawn);
            frame(context);
        }
    }

    /**
     * The column near the middle of the ground with the most open rows, the Geode Fields' counted three times, since
     * they have the fewest. What rock is left in its way is opened as a pod's bore would, with a lamp in it.
     */
    private static BlockPos shaft(MinecraftServer server, int bottom, int top) {
        ServerLevel level = TestLayers.level(server, LAYER);
        Zones.Span fields = Zones.span(TestLayers.band(level, LAYER), 0);
        BlockPos best = BlockPos.ZERO;
        int most = -1;
        for (int x = COLUMN - 40; x <= COLUMN + 40; x += 2) {
            for (int z = COLUMN - 40; z <= COLUMN + 40; z += 2) {
                int open = 0;
                for (int y = bottom; y <= top; y++) {
                    if (level.getBlockState(new BlockPos(x, y, z)).isAir()) {
                        open += y >= fields.low() ? 3 : 1;
                    }
                }
                if (open > most) {
                    most = open;
                    best = new BlockPos(x, top, z);
                }
            }
        }
        for (int y = bottom - 2; y <= top + 1; y++) {
            boolean bored = !level.getBlockState(best.atY(y)).isAir();
            for (BlockPos pos : BlockPos.betweenClosed(
                    best.offset(-1, 0, -1).atY(y), best.offset(1, 0, 1).atY(y))) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
            if (bored && y % 6 == 0) {
                level.setBlock(best.atY(y), Blocks.LIGHT.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
        return best;
    }

    private static String dashed(String zone) {
        return zone.replace('_', '-');
    }

    private void still(ClientGameTestContext context, TestSingleplayerContext world, CharterId charter, Spot spot) {
        view(context, world, spot);
        String name = dashed(spot.zone());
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
        String name = zoneName(level, rows);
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

    /** The sale ores of each zone, top zone first, as its fill places them. */
    private static final List<List<OreType>> ORES = List.of(
            List.of(
                    OreType.EINSTEINIUM,
                    OreType.FERMIUM,
                    OreType.MENDELEVIUM,
                    OreType.NOBELIUM,
                    OreType.LAWRENCIUM,
                    OreType.CICATRIUM),
            List.of(
                    OreType.EINSTEINIUM,
                    OreType.FERMIUM,
                    OreType.MENDELEVIUM,
                    OreType.NOBELIUM,
                    OreType.LAWRENCIUM,
                    OreType.CICATRIUM,
                    OreType.EMERALD),
            List.of(
                    OreType.EINSTEINIUM,
                    OreType.FERMIUM,
                    OreType.MENDELEVIUM,
                    OreType.NOBELIUM,
                    OreType.LAWRENCIUM,
                    OreType.EMERALD,
                    OreType.RUBY));

    /** Blocks from the eye to the wall. */
    private static final int WALL = 5;

    /** A room cut in the middle of a zone's rock, its far wall set with each of the zone's ores and some crystal. */
    private static Spot oreRoom(MinecraftServer server, int zone) {
        ServerLevel level = TestLayers.level(server, LAYER);
        Zones.Span rows = Zones.span(TestLayers.band(level, LAYER), zone);
        BlockPos eye = new BlockPos(COLUMN, (rows.low() + rows.high()) / 2, COLUMN);
        room(level, eye, 5, 3, 3);
        BlockState rock = LayerBlocks.HORNFELS.defaultBlockState();
        List<OreType> ores = ORES.get(zone);
        for (int i = 0; i < 2 * ores.size(); i++) {
            BlockPos at = eye.offset(-4 + i * 4 % 9, 2 - i * 4 / 9 % 5, WALL);
            level.setBlockAndUpdate(at, ((OreBlock) OreRegistry.block(ores.get(i % ores.size()))).in(rock));
        }
        for (int across : new int[] {-3, 1, 3}) {
            BlockPos at = eye.offset(across, across == 1 ? -2 : 1, WALL);
            level.setBlockAndUpdate(
                    at,
                    zone == 2
                            ? LayerBlocks.CRYSTAL_THREAD.defaultBlockState()
                            : LayerBlocks.LATTICE_CRYSTAL.defaultBlockState());
        }
        return new Spot(zoneName(level, rows), Vec3.atCenterOf(eye), new Vec3(0, 0, 1));
    }

    /** A tall room cut through the contact over a zone, lit from top to bottom. */
    private static Spot contactRoom(MinecraftServer server, int zone) {
        ServerLevel level = TestLayers.level(server, LAYER);
        Zones.Span rows = Zones.span(TestLayers.band(level, LAYER), zone);
        BlockPos eye = new BlockPos(COLUMN, rows.high(), COLUMN + 40);
        int tall = zone == 1 ? 14 : 28;
        room(level, eye.offset(0, 0, -tall + WALL), 16, tall, tall);
        return new Spot(zoneName(level, rows), Vec3.atCenterOf(eye.offset(0, 0, -tall + WALL)), new Vec3(0, 0, 1));
    }

    /** A room of air in solid rock round {@code eye}, {@code deep} blocks ahead of it, with light all through. */
    private static void room(ServerLevel level, BlockPos eye, int half, int tall, int deep) {
        BlockPos low = eye.offset(-half - 2, -tall - 2, -3);
        BlockPos high = eye.offset(half + 2, tall + 2, deep + WALL);
        for (BlockPos pos : BlockPos.betweenClosed(low, high)) {
            boolean open = Math.abs(pos.getX() - eye.getX()) <= half
                    && Math.abs(pos.getY() - eye.getY()) <= tall
                    && pos.getZ() - eye.getZ() < Math.max(deep, WALL)
                    && pos.getZ() - eye.getZ() > -2;
            boolean lamp = open
                    && (pos.getX() - eye.getX()) % 6 == 0
                    && (pos.getY() - eye.getY()) % 6 == 0
                    && pos.getZ() - eye.getZ() == Math.max(0, deep - 7);
            level.setBlock(
                    pos,
                    lamp
                            ? Blocks.LIGHT.defaultBlockState()
                            : open ? Blocks.AIR.defaultBlockState() : LayerBlocks.HORNFELS.defaultBlockState(),
                    Block.UPDATE_ALL);
        }
    }

    private static String zoneName(ServerLevel level, Zones.Span rows) {
        LayerChain.Band band = TestLayers.band(level, LAYER);
        return Zones.of(LAYER, band.minY(), band.height(), rows.low())
                .orElseThrow()
                .id()
                .getPath();
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
