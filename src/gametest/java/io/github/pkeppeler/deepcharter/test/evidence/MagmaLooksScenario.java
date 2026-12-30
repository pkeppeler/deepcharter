package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.FixedPlace;
import io.github.pkeppeler.deepcharter.layer.FixedSites;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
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
import io.github.pkeppeler.deepcharter.transmission.TransmissionTriggers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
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
 * Evidence scenario "magma-looks" (#2717): one zone of layer 6 as the build under test draws it, in a world as it
 * generates: by its own light, by a lit pod's, and its ores in its rock by the pod's lamp, and a film of a beat and
 * more. {@value #ZONE} names the zone by its index, 0 for the Cinder Crust. With none named it takes the stills of all
 * three and films one way down through them, from the roof of the layer to its floor.
 */
public class MagmaLooksScenario extends EvidenceScenario {
    private static final String ZONE = "DEEPCHARTER_MAGMA_ZONE";
    private static final int LAYER = 6;
    private static final int COLUMN = 1000;
    private static final int CHUNKS = 5;
    private static final double EYE = 1.62;
    private static final int RENDER_DISTANCE = 8;
    private static final double POD_AHEAD = 10;
    /** How far to the right of the view the pod stands. */
    private static final double POD_ASIDE = 4;
    /** Ticks filmed: the beat is 100. */
    private static final int FILMED = 160;
    /** Degrees the camera turns to each side in a zone without rivers. */
    private static final float PAN = 30;

    private record Spot(Vec3 eye, Vec3 ahead) {}

    @Override
    protected String name() {
        return "magma-looks";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        String named = System.getenv(ZONE);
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
                ClientChecks.withRenderDistance(context, RENDER_DISTANCE, () -> {
                    CharterId charter = ready(context, world);
                    if (named != null) {
                        shoot(context, world, charter, Integer.parseInt(named), true);
                        return;
                    }
                    for (int zone = 0; zone < Zones.count(LAYER); zone++) {
                        shoot(context, world, charter, zone, false);
                    }
                    descend(context, world);
                });
            } finally {
                EvidencePins.reset();
            }
        });
    }

    /** The camera's player, who owns a charter for the pods. */
    private static CharterId ready(ClientGameTestContext context, TestSingleplayerContext world) {
        CharterId charter = world.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server);
            player.setGameMode(GameType.CREATIVE);
            player.getInventory().clearContent();
            player.getAbilities().mayfly = true;
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            player.setPermanentlyInvulnerable(true);
            Charters.found(server, player.getUUID(), "Magma Looks Co.");
            CharterId founded = Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
            // The messages of the layers above are past for a crew this deep.
            TransmissionTriggers.passTo(server, founded, LAYER, Zones.count(LAYER) - 1, true, List.of());
            return founded;
        });
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        return charter;
    }

    private void shoot(
            ClientGameTestContext context, TestSingleplayerContext world, CharterId charter, int zone, boolean alone) {
        String of = alone
                ? ""
                : List.of("cinder-crust-", "arteries-", "checkpoint-").get(zone);
        Spot spot = world.getServer().computeOnServer(server -> zone == 2 ? gate(server) : best(server, zone));
        view(context, world, spot);
        shootSettled(context, of + "own-light", spot.eye());
        if (!alone) {
            context.waitTicks(1);
        } else {
            Aim aim = Aim.from(spot.eye(), spot.eye().add(spot.ahead()));
            for (int tick = 0; tick < FILMED; tick++) {
                // The camera holds still before a river's beat, and looks round where nothing moves.
                float turn = zone == 1 ? 0 : (float) (PAN * Math.sin(2 * Math.PI * tick / FILMED));
                context.runOnClient(client -> ClientSession.player(client).setYRot(aim.yaw() + turn));
                frame(context);
                // tick-wait: a frame for each tick of the beat
                context.waitTick();
            }
        }
        PodEntity pod = lit(world, charter, spot);
        // tick-wait: the lights part sets its light block and the beam reaches full length over the pod's next ticks
        context.waitTicks(60);
        shootSettled(context, of + "pod-lamp", spot.eye());
        world.getServer().runOnServer(server -> {
            pod.discard();
            stand(TestLayers.level(server, LAYER), spot, Blocks.AIR);
        });
        Spot wall = world.getServer().computeOnServer(server -> oreRoom(server, zone));
        view(context, world, wall);
        PodEntity lamp = lit(world, charter, new Spot(wall.eye().add(0, 0, -POD_AHEAD - 4), wall.ahead()));
        // tick-wait: as above, for the ores by the pod's lamp
        context.waitTicks(60);
        shootSettled(context, of + "ores-by-lamp", wall.eye());
        world.getServer().runOnServer(server -> lamp.discard());
    }

    /** Films the way down one column, a row a frame, the camera turning once round on the way. */
    private void descend(ClientGameTestContext context, TestSingleplayerContext world) {
        int top = CampaignBands.LAYER_6.maxY() - 4;
        int bottom = CampaignBands.LAYER_6.minY() + LayerTuning.DEFAULT.crustThickness() + 12;
        BlockPos column = world.getServer().computeOnServer(server -> shaft(server, bottom, top));
        view(context, world, new Spot(Vec3.atCenterOf(column), new Vec3(0, -0.6, 1)));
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

    /** The column of the ground with the most open rows, what rock is in its way opened as a bore would, and lit. */
    private static BlockPos shaft(MinecraftServer server, int bottom, int top) {
        ServerLevel level = TestLayers.level(server, LAYER);
        BlockPos best = BlockPos.ZERO;
        int most = -1;
        for (int x = COLUMN - 40; x <= COLUMN + 40; x += 2) {
            for (int z = COLUMN - 40; z <= COLUMN + 40; z += 2) {
                int open = 0;
                boolean wet = false;
                for (int y = bottom; y <= top; y++) {
                    BlockState state = level.getBlockState(new BlockPos(x, y, z));
                    open += state.isAir() ? 1 : 0;
                    wet |= state.is(Blocks.LAVA);
                }
                if (!wet && open > most) {
                    most = open;
                    best = new BlockPos(x, top, z);
                }
            }
        }
        for (int y = bottom - 2; y <= top + 1; y++) {
            boolean bored = !level.getBlockState(best.atY(y)).isAir();
            for (BlockPos pos : BlockPos.betweenClosed(
                    best.offset(-1, 0, -1).atY(y), best.offset(1, 0, 1).atY(y))) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            if (bored && y % 6 == 0) {
                level.setBlock(best.atY(y), Blocks.LIGHT.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        return best;
    }

    private static PodEntity lit(TestSingleplayerContext world, CharterId charter, Spot spot) {
        return world.getServer().computeOnServer(server -> {
            ServerLevel level = TestLayers.level(server, LAYER);
            PodEntity pod = TestEntities.create(PodRegistry.HAULER, level);
            pod.setPos(podAt(spot));
            pod.setYRot((float) (Mth.atan2(-spot.ahead().x, spot.ahead().z) * Mth.RAD_TO_DEG));
            stand(level, spot, Blocks.BARRIER);
            level.addFreshEntity(pod);
            PodComponents.register(pod, charter);
            PodCoat.paint(pod, HullPaint.COBALT);
            PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.LIGHTS, 4, charter));
            return pod;
        });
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

    private static void stand(ServerLevel level, Spot spot, Block block) {
        BlockPos under = BlockPos.containing(podAt(spot)).below();
        for (BlockPos pos : BlockPos.betweenClosed(under.offset(-2, 0, -2), under.offset(2, 0, 2))) {
            if (level.getBlockState(pos).isAir() || level.getBlockState(pos).is(Blocks.BARRIER)) {
                level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    private static Vec3 podAt(Spot spot) {
        Vec3 right = spot.ahead().cross(new Vec3(0, 1, 0)).normalize();
        Vec3 at = spot.eye()
                .add(spot.ahead().scale(POD_AHEAD))
                .add(right.scale(POD_ASIDE))
                .add(0, -1.6, 0);
        return new Vec3(at.x, Math.floor(at.y), at.z);
    }

    private void view(ClientGameTestContext context, TestSingleplayerContext world, Spot spot) {
        Aim aim = Aim.from(spot.eye(), spot.eye().add(spot.ahead().scale(20)));
        world.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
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

    /** Checkpoint's gate, from the floor a crew comes in by. */
    private static Spot gate(MinecraftServer server) {
        ServerLevel level = TestLayers.level(server, LAYER);
        BlockPos middle = FixedSites.middle(level, FixedPlace.CHECKPOINT).orElseThrow();
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                level.getChunk((middle.getX() >> 4) + dx, (middle.getZ() >> 4) + dz);
            }
        }
        return new Spot(Vec3.atCenterOf(middle.offset(-19, 6, -5)), new Vec3(1, -0.08, 0.2).normalize());
    }

    /** The view of a zone with the most lava at the most distances, or down the longest tube. */
    private static Spot best(MinecraftServer server, int zone) {
        ServerLevel level = TestLayers.level(server, LAYER);
        for (int dx = -CHUNKS; dx <= CHUNKS; dx++) {
            for (int dz = -CHUNKS; dz <= CHUNKS; dz++) {
                level.getChunk((COLUMN >> 4) + dx, (COLUMN >> 4) + dz);
            }
        }
        Zones.Span rows = Zones.span(TestLayers.band(level, LAYER), zone);
        int reach = CHUNKS * 16 - 20;
        double most = -1;
        Spot best = null;
        for (int x = COLUMN - reach; x <= COLUMN + reach; x += 4) {
            for (int z = COLUMN - reach; z <= COLUMN + reach; z += 4) {
                for (int y = rows.low() + 8; y <= rows.high() - 4; y += 3) {
                    BlockPos cell = new BlockPos(x, y, z);
                    if (!level.getBlockState(cell).isAir()) {
                        continue;
                    }
                    for (int turn = 0; turn < 8; turn++) {
                        double yaw = turn * Math.PI / 4;
                        Spot spot = new Spot(
                                Vec3.atCenterOf(cell), new Vec3(Math.sin(yaw), -0.22, Math.cos(yaw)).normalize());
                        AABB pod = AABB.ofSize(podAt(spot).add(0, 2, 0), 4.2, 4, 4.2);
                        double score = level.noCollision(pod) ? score(level, spot) : -1;
                        if (score > most) {
                            most = score;
                            best = spot;
                        }
                    }
                }
            }
        }
        if (best == null) {
            throw new AssertionError("no view with room for a pod in zone " + zone);
        }
        return best;
    }

    private static double score(ServerLevel level, Spot spot) {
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
                        ClipContext.Fluid.ANY,
                        CollisionContext.empty()));
                double far = hit.getLocation().distanceTo(spot.eye());
                if (far < 3.5) {
                    return -1;
                }
                score += Math.min(far, 48) / 48;
                BlockState state = hit.getType() == HitResult.Type.MISS
                        ? Blocks.AIR.defaultBlockState()
                        : level.getBlockState(hit.getBlockPos());
                score += state.is(LayerBlocks.ARTERY) ? 2 : state.is(Blocks.LAVA) ? 0.7 : 0;
            }
        }
        return score;
    }

    /** The sale ores of each zone, top zone first, dearest first. */
    private static final List<List<OreType>> ORES = List.of(
            List.of(OreType.RUBY, OreType.EMERALD, OreType.LAWRENCIUM, OreType.NOBELIUM, OreType.FERMIUM),
            List.of(OreType.RUTHERFORDIUM, OreType.RUBY, OreType.LAWRENCIUM, OreType.EMERALD, OreType.FERMIUM),
            List.of(OreType.DUBNIUM, OreType.RUTHERFORDIUM, OreType.RUBY, OreType.LAWRENCIUM, OreType.NOBELIUM));

    /** Blocks from the eye to the wall. */
    private static final int WALL = 5;

    /** A room cut in the middle of a zone's rock, with the zone's ores in its far wall and a vein of still lava. */
    private static Spot oreRoom(MinecraftServer server, int zone) {
        ServerLevel level = TestLayers.level(server, LAYER);
        Zones.Span rows = Zones.span(TestLayers.band(level, LAYER), zone);
        BlockPos eye = new BlockPos(COLUMN, (rows.low() + rows.high()) / 2, COLUMN);
        BlockState rock = LayerBlocks.SCORIA.defaultBlockState();
        for (BlockPos pos : BlockPos.betweenClosed(eye.offset(-8, -5, -14), eye.offset(8, 5, WALL + 2))) {
            boolean open = Math.abs(pos.getX() - eye.getX()) <= 6
                    && Math.abs(pos.getY() - eye.getY()) <= 3
                    && pos.getZ() - eye.getZ() < WALL
                    && pos.getZ() - eye.getZ() > -13;
            level.setBlock(pos, open ? Blocks.AIR.defaultBlockState() : rock, Block.UPDATE_CLIENTS);
        }
        List<OreType> ores = ORES.get(zone);
        for (int i = 0; i < 2 * ores.size(); i++) {
            BlockPos at = eye.offset(-4 + i * 4 % 9, 2 - i * 4 / 9, WALL);
            level.setBlock(
                    at, ((OreBlock) OreRegistry.block(ores.get(i % ores.size()))).in(rock), Block.UPDATE_CLIENTS);
        }
        // Lava in the floor before the wall, so the ores are seen beside it.
        for (int x = -5; x <= -2; x++) {
            level.setBlock(eye.offset(x, -4, WALL - 1), Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        return new Spot(Vec3.atCenterOf(eye), new Vec3(0, 0, 1));
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
