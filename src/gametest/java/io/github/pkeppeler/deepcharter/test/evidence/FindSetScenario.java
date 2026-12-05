package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.plinth.FindSetTuning;
import io.github.pkeppeler.deepcharter.colony.plinth.FindSets;
import io.github.pkeppeler.deepcharter.colony.plinth.PlinthBlockEntity;
import io.github.pkeppeler.deepcharter.colony.plinth.PlinthRegistry;
import io.github.pkeppeler.deepcharter.ore.Find;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "find-set" for #1878: three plinths on the colony's square, south of the Host. On the first the
 * claim-era tools arrive one by one (stills at one, three and five of six, the plaque reading its count and "???"),
 * then the last completes the rig and its moment plays; the relics and the fossils follow, each with its moment, and a
 * last still shows the three whole trophies with their plaques named.
 */
public class FindSetScenario extends EvidenceScenario {
    /** The plinths' places, in blocks east and south of the pad's centre on the square's floor: clear of the Host. */
    private static final List<BlockPos> PLINTHS =
            List.of(new BlockPos(-8, 0, 7), new BlockPos(0, 0, 7), new BlockPos(8, 0, 7));
    /** Ticks for a placed part's chunk update to reach the client and the frame to settle. */
    private static final int SETTLE_TICKS = 10;
    /** A standing player's eye height: the camera sits there above the feet it is put at. */
    private static final double EYE = 1.62;

    @Override
    protected String name() {
        return "find-set";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            BlockPos feet = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set noon");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "weather clear");
                Charters.found(
                        server,
                        player.getUUID(),
                        "Evidence " + UUID.randomUUID().toString().substring(0, 6));
                // The square's floor is a block above the pad's centre, as the layout's anchors are (the Host's feet
                // are 5 higher, on his plinth).
                return Colony.placed(server).orElseThrow().center().above();
            });
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                for (BlockPos offset : PLINTHS) {
                    stand(server.overworld(), player, feet.offset(offset));
                }
                player.setGameMode(GameType.SPECTATOR);
            });
            Vec3 middle = Vec3.atCenterOf(feet.offset(PLINTHS.get(1))).add(0, 1.5, 0);
            Vec3 claimPlinth = Vec3.atCenterOf(feet.offset(PLINTHS.get(0))).add(0, 1.2, 0);
            Vec3 close = claimPlinth.add(1.2, 0.9, 3.8);
            teleportLooking(singleplayer, close.subtract(0, EYE, 0), close, claimPlinth);
            context.waitTicks(SETTLE_TICKS * 4); // tick-wait: the colony's chunks render before the first still
            ClientChecks.withHudHidden(context, () -> {
                screenshot(context, "find-set-empty");
                List<Find> claim = Find.of(FindKind.CLAIM_TOOLS);
                for (int i = 0; i < claim.size(); i++) {
                    place(singleplayer, feet.offset(PLINTHS.get(0)), claim.get(i));
                    context.waitTicks(SETTLE_TICKS); // tick-wait: the plinth's update reaches the client
                    frame(context);
                    if (i == 0 || i == 2 || i == 4) {
                        screenshot(context, "find-set-claim-" + (i + 1) + "-of-6");
                    }
                }
                tickFrames(context, FindSetTuning.DEFAULT.momentTicks());
                screenshot(context, "find-set-claim-whole");
                Vec3 wide = middle.add(0, 5.0, 5.5);
                teleportLooking(singleplayer, wide.subtract(0, EYE, 0), wide, middle);
                context.waitTicks(SETTLE_TICKS * 2); // tick-wait: the wider view renders
                for (int set = 1; set < PLINTHS.size(); set++) {
                    FindKind kind = FindKind.values()[set];
                    for (Find find : Find.of(kind)) {
                        place(singleplayer, feet.offset(PLINTHS.get(set)), find);
                        context.waitTicks(SETTLE_TICKS / 2); // tick-wait: one part a beat, for the recording
                        frame(context);
                    }
                    tickFrames(context, FindSetTuning.DEFAULT.momentTicks());
                }
                screenshot(context, "find-set-all-whole");
            });
        }
    }

    /** A plinth at {@code pos}, facing south toward the camera, stood for {@code player}'s charter. */
    private static void stand(ServerLevel level, ServerPlayer player, BlockPos pos) {
        for (BlockPos clear : BlockPos.betweenClosed(pos.offset(-3, 0, -2), pos.offset(3, 4, 2))) {
            level.setBlock(clear, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        BlockState state =
                PlinthRegistry.PLINTH.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH);
        level.setBlock(pos, state, Block.UPDATE_ALL);
        state.getBlock().setPlacedBy(level, pos, state, player, new ItemStack(PlinthRegistry.PLINTH_ITEM));
    }

    /** The player places {@code find} on the plinth at {@code pos}, as a click does. */
    private static void place(TestSingleplayerContext singleplayer, BlockPos pos, Find find) {
        singleplayer.getServer().runOnServer(server -> placeOnServer(server, pos, find));
    }

    private static void placeOnServer(MinecraftServer server, BlockPos pos, Find find) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        if (!(server.overworld().getBlockEntity(pos) instanceof PlinthBlockEntity plinth)) {
            throw new AssertionError("no plinth at " + pos);
        }
        FindSets.place(player, plinth, FindRegistry.stack(find));
        CharterId charter = plinth.charter()
                .orElseThrow(() -> new AssertionError("the plinth at " + pos + " stands for no charter"));
        if (!plinth.placed().contains(find)) {
            throw new AssertionError("the plinth of " + charter + " at " + pos + " did not take " + find);
        }
    }
}
