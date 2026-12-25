package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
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
 * station standing round the service apron (#1435). Positions come from the colony's anchors and the placed hangar
 * console.
 */
public class CrtTerminalsScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 60;
    /** How far from the colony's centre a building's terminal can stand. */
    private static final int REACH = 48;

    private static final int REACH_UP = 8;
    private static final double EYE = 1.62;
    private static final double FRONT_DISTANCE = 2.6;
    private static final double QUARTER_DISTANCE = 3.0;
    private static final double APRON_OUT = 9;
    private static final int[] APRON_LIFTS = {3, 5, 7, 9, 12};
    private static final double QUARTER_DEGREES = 40;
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
                        .ifPresent(anchor ->
                                terminals.put(type.id().getPath(), spot(server, TestColony.anchor(colony, anchor))));
            }
            HangarConsole.find(server).ifPresent(pos -> terminals.put("hangar_console", spot(server, pos)));
            // A building's own terminal stands inside it and has no plinth anchor.
            for (Building building : Building.values()) {
                building.terminal()
                        .ifPresent(type ->
                                terminals.put(type.id().getPath(), spot(server, standing(server, colony, type))));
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
            // Both halves are in the frame: the aim is the seam between the cabinet and the monitor, a little above.
            Vec3 screen = centre.add(0, 0.9, 0);
            // The terminal's own facing says which side the screen is on.
            Vec3 out = new Vec3(spot.facing().getStepX(), 0, spot.facing().getStepZ());
            Vec3 front = centre.add(out.scale(FRONT_DISTANCE)).add(0, 1.2, 0);
            Vec3 threeQuarter = centre.add(
                            out.yRot((float) Math.toRadians(QUARTER_DEGREES)).scale(QUARTER_DISTANCE))
                    .add(0, 1.7, 0);
            look(singleplayer, front, screen);
            context.waitTicks(SETTLE_TICKS);
            screenshot(context, terminal.getKey() + "-front");
            // The recording: a slow swing from the front round to three quarters, one frame a step.
            for (int i = 0; i < SWING_FRAMES; i++) {
                look(singleplayer, front.lerp(threeQuarter, (double) i / (SWING_FRAMES - 1)), screen);
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            context.waitTicks(SETTLE_TICKS);
            screenshot(context, terminal.getKey() + "-three-quarter");
        }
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

    private record Spot(BlockPos pos, Direction facing) {}

    /** Where the lower half of the colony's {@code type} terminal stands. */
    private static BlockPos standing(MinecraftServer server, ColonySite.Placed colony, TerminalType type) {
        BlockPos centre = colony.center();
        for (BlockPos pos : BlockPos.betweenClosed(
                centre.offset(-REACH, -REACH_UP, -REACH), centre.offset(REACH, REACH_UP, REACH))) {
            BlockState state = server.overworld().getBlockState(pos);
            if (state.is(type.block())
                    && !server.overworld().getBlockState(pos.below()).is(type.block())) {
                return pos.immutable();
            }
        }
        throw new AssertionError("no " + type.id() + " terminal stands in the colony");
    }

    private static Spot spot(MinecraftServer server, BlockPos pos) {
        return new Spot(pos, server.overworld().getBlockState(pos).getValue(BlockStateProperties.HORIZONTAL_FACING));
    }

    /** Puts the player's eyes at {@code eye}, looking at {@code target}. */
    private static void look(TestSingleplayerContext singleplayer, Vec3 eye, Vec3 target) {
        teleportLooking(singleplayer, eye.subtract(0, EYE, 0), eye, target);
    }
}
