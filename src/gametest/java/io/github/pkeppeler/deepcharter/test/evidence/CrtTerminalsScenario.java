package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Evidence scenario "crt-terminals" for #857: every colony terminal, the two-block Company cabinet with its CRT
 * monitor, close up from the side it faces and then from three quarters, and the pump, the ore processor and the repair
 * station standing round the service apron (#1435). Positions come from the colony's anchors, the placed hangar
 * console and, for a building's own terminal, its site in the colony layout.
 */
public class CrtTerminalsScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 60;
    private static final double EYE = 1.62;
    /** How far out the camera stands, the first that works: a terminal inside a building has little room. */
    private static final double[] FRONT_DISTANCES = {2.6, 2.2, 1.8, 1.4};

    private static final double[] QUARTER_DISTANCES = {3.0, 2.5, 2.0, 1.6, 1.2};
    private static final double[] FRONT_ANGLES = {0, 15, -15};
    /** A front camera nearer than this takes {@link #WIDE_FOV}. */
    private static final double ROOMY_DISTANCE = 2.0;

    private static final int WIDE_FOV = 105;
    private static final int USUAL_FOV = 70;
    private static final double AIM = 0.9;
    private static final double CLOSE_AIM = 0.7;

    private static final double APRON_OUT = 9;
    private static final int[] APRON_LIFTS = {3, 5, 7, 9, 12};
    private static final double[] QUARTER_ANGLES = {40, -40, 30, -30, 20, -20};
    /** Where a room is cramped the monitor's hood hides the screen from far aside, so the camera swings less. */
    private static final double[] CLOSE_QUARTER_ANGLES = {20, -20, 15, -15};

    private static final int SWING_FRAMES = 8;
    private static final int TICKS_PER_FRAME = 2;

    @Override
    protected String name() {
        return "crt-terminals";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            EvidencePins.handsHidden = true;
            EvidencePins.itemNameHidden = true;
            try {
                ClientChecks.withHudHidden(context, () -> tour(context, singleplayer));
            } finally {
                EvidencePins.reset();
            }
        }
    }

    private void tour(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        Map<String, Spot> terminals = new LinkedHashMap<>();
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setPermanentlyInvulnerable(true);
            player.getInventory().clearContent();
            player.getAbilities().mayfly = true;
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set noon");
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "weather clear");
        });
        ColonySite.Placed colony = singleplayer
                .getServer()
                .computeOnServer(server -> Colony.placed(server)
                        .orElseThrow(() -> new AssertionError("the colony was not built when the world started")));
        singleplayer.getServer().runOnServer(TownPowers::wakeTown);
        singleplayer.getServer().runOnServer(server -> {
            for (TerminalType type : TerminalTypes.all()) {
                ColonyAnchor.forTerminal(type)
                        .ifPresent(anchor -> terminals.put(
                                type.id().getPath(), spot(server, TestColony.anchor(colony, anchor), type)));
            }
            HangarConsole.find(server).ifPresent(pos -> terminals.put("hangar_console", console(server, pos)));
            // A building's own terminal stands inside it and has no plinth anchor.
            Map<String, ColonyLayout.Site> buildings =
                    ColonyLayout.read(server).power().orElseThrow().buildings();
            for (Building building : Building.values()) {
                building.terminal().ifPresent(type -> {
                    ColonyLayout.Site site = Objects.requireNonNull(buildings.get(building.id()), building.id());
                    BlockPos pos = colony.center().offset(site.terminal().orElseThrow());
                    terminals.put(type.id().getPath(), spot(server, pos, type));
                });
            }
        });
        Set<String> missing = new TreeSet<>();
        for (TerminalType type : TerminalTypes.all()) {
            if (type.id().getNamespace().equals(DeepCharter.MOD_ID)
                    && !terminals.containsKey(type.id().getPath())) {
                missing.add(type.id().getPath());
            }
        }
        if (!missing.isEmpty()) {
            throw new AssertionError("no terminal was found in the colony for " + missing);
        }
        for (Map.Entry<String, Spot> terminal : terminals.entrySet()) {
            Spot spot = terminal.getValue();
            Vec3 centre = Vec3.atCenterOf(spot.pos());
            // Both halves are in the frame: from where there is room, the aim is the seam between the cabinet and the
            // monitor, a little above.
            String name = terminal.getKey();
            Vec3 front = eye(singleplayer, name + " from the front", spot, FRONT_ANGLES, FRONT_DISTANCES, 1.2);
            // A camera that has to stand close takes a wider lens, so the whole cabinet stays in the frame.
            boolean close = front.subtract(centre).horizontalDistance() < ROOMY_DISTANCE;
            Vec3 threeQuarter = eye(
                    singleplayer,
                    name + " from three quarters",
                    spot,
                    close ? CLOSE_QUARTER_ANGLES : QUARTER_ANGLES,
                    QUARTER_DISTANCES,
                    close ? 1.2 : 1.7);
            context.runOnClient(client -> client.options.fov().set(close ? WIDE_FOV : USUAL_FOV));
            // From close up the aim is lower, so the cabinet's foot is not cut off.
            Vec3 screen = centre.add(0, close ? CLOSE_AIM : AIM, 0);
            look(singleplayer, front, screen);
            context.waitTicks(SETTLE_TICKS);
            screenshot(context, terminal.getKey() + "-front");
            boolean closeAside = threeQuarter.subtract(centre).horizontalDistance() < ROOMY_DISTANCE;
            // The recording: a slow swing from the front round to three quarters, one frame a step.
            for (int i = 0; i < SWING_FRAMES; i++) {
                look(singleplayer, front.lerp(threeQuarter, (double) i / (SWING_FRAMES - 1)), screen);
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            context.runOnClient(client -> client.options.fov().set(closeAside ? WIDE_FOV : USUAL_FOV));
            context.waitTicks(SETTLE_TICKS);
            screenshot(context, terminal.getKey() + "-three-quarter");
        }
        context.runOnClient(client -> client.options.fov().set(USUAL_FOV));
        // The three terminals round the service apron from past its open side, raised until nothing (the street lamps,
        // a building) stands between the camera and any of them.
        Vec3 apronEye = singleplayer.getServer().computeOnServer(server -> clearViewOfTheApron(server, terminals));
        look(singleplayer, apronEye, apronMiddle(terminals));
        context.waitTicks(SETTLE_TICKS);
        screenshot(context, "terminals-round-the-apron");
        frame(context);
    }

    /** The service terminals round the apron (#1435): the pump, the ore processor and the repair station. */
    private static final List<String> APRON = List.of("fuel_pump", "ore_processor", "repair_station");

    private static List<Spot> apron(Map<String, Spot> terminals) {
        return APRON.stream()
                .map(name -> Objects.requireNonNull(terminals.get(name), () -> "no " + name + " in the colony"))
                .toList();
    }

    /** The middle of the apron terminals' monitors. */
    private static Vec3 apronMiddle(Map<String, Spot> terminals) {
        Vec3 sum = Vec3.ZERO;
        for (Spot spot : apron(terminals)) {
            sum = sum.add(Vec3.atCenterOf(spot.pos()));
        }
        return sum.scale(1.0 / APRON.size()).add(0, 0.9, 0);
    }

    /**
     * An eye position out past the apron's open side, at growing heights: the first from which a ray reaches the
     * monitor of each apron terminal without hitting another block first. The open side is the way the terminals'
     * facings add up to: they face the apron from every side but its mouth. Fails when no height sees all three.
     */
    private static Vec3 clearViewOfTheApron(MinecraftServer server, Map<String, Spot> terminals) {
        Vec3 out = Vec3.ZERO;
        for (Spot spot : apron(terminals)) {
            out = out.add(spot.facing().getStepX(), 0, spot.facing().getStepZ());
        }
        if (out.lengthSqr() == 0) {
            throw new AssertionError("the apron terminals' facings cancel out: the apron has no open side");
        }
        Vec3 middle = apronMiddle(terminals);
        for (int lift : APRON_LIFTS) {
            Vec3 eye = middle.add(out.normalize().scale(APRON_OUT)).add(0, lift, 0);
            if (apron(terminals).stream().allMatch(spot -> sees(server, eye, spot))) {
                return eye;
            }
        }
        throw new AssertionError(
                "no clear view of the service apron's terminals, up to " + APRON_LIFTS[APRON_LIFTS.length - 1]);
    }

    private static boolean sees(MinecraftServer server, Vec3 eye, Spot spot) {
        for (int half = 0; half <= 1; half++) {
            BlockPos block = spot.pos().above(half);
            BlockHitResult hit = server.overworld()
                    .clip(new ClipContext(
                            eye,
                            Vec3.atCenterOf(block).add(0, 0, 0),
                            ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE,
                            CollisionContext.empty()));
            if (hit.getType() != HitResult.Type.MISS && !hit.getBlockPos().equals(block)) {
                return false;
            }
        }
        return true;
    }

    /**
     * The first eye, over the distances and then the angles off the terminal's facing, that is in open air and sees
     * both halves of the terminal. Fails when none does: a still from anywhere else shows a wall.
     */
    private static Vec3 eye(
            TestSingleplayerContext singleplayer,
            String what,
            Spot spot,
            double[] angles,
            double[] distances,
            double lift) {
        return singleplayer.getServer().computeOnServer(server -> {
            // The terminal's own facing says which side the screen is on.
            Vec3 out = new Vec3(spot.facing().getStepX(), 0, spot.facing().getStepZ());
            for (double distance : distances) {
                for (double angle : angles) {
                    Vec3 eye = Vec3.atCenterOf(spot.pos())
                            .add(out.yRot((float) Math.toRadians(angle)).scale(distance))
                            .add(0, lift, 0);
                    if (server.overworld()
                                    .getBlockState(BlockPos.containing(eye))
                                    .isAir()
                            && sees(server, eye, spot)) {
                        return eye;
                    }
                }
            }
            throw new AssertionError("no clear view of the " + what);
        });
    }

    private record Spot(BlockPos pos, Direction facing) {}

    /** The hangar console, which is no terminal type of the colony's plinths. */
    private static Spot console(MinecraftServer server, BlockPos pos) {
        BlockState state = server.overworld().getBlockState(pos);
        return new Spot(pos, state.getValue(BlockStateProperties.HORIZONTAL_FACING));
    }

    private static Spot spot(MinecraftServer server, BlockPos pos, TerminalType type) {
        BlockState state = server.overworld().getBlockState(pos);
        if (!state.is(type.block())) {
            throw new AssertionError("no " + type.id() + " terminal stands at " + pos.toShortString() + ", " + state);
        }
        return new Spot(pos, state.getValue(BlockStateProperties.HORIZONTAL_FACING));
    }

    /** Puts the player's eyes at {@code eye}, looking at {@code target}. */
    private static void look(TestSingleplayerContext singleplayer, Vec3 eye, Vec3 target) {
        teleportLooking(singleplayer, eye.subtract(0, EYE, 0), eye, target);
    }
}
