package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.layer.HandDepth;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

/**
 * An iron pick in the Stone Benches, three doublings below the first zone, and at the breach crust of layer 1
 * ({@link HandBreakCases}): the client predicts the slowed break the server checks, and the crust refuses it.
 */
public class HandBreakIronClientTest extends HandBreakCases implements FabricClientGameTest {
    /** Doublings below the first zone's floor that the rock sits: 8 times vanilla's 7.5 ticks. */
    private static final int DOUBLINGS = 3;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        runCases(context);
    }

    @Override
    void cases(ClientGameTestContext context, TwoPlayerServer two) {
        Block rock = LayerBlocks.PACKED_SHALE;
        int rows = DOUBLINGS * LayerTuning.DEFAULT.handBreak().doublingRows();
        int zoneFloor = HandDepth.firstZoneFloor(
                two.server().computeOnServer(server -> TestLayers.band(TestLayers.level(server, 1), 1)));
        // prepare() sets the block two above the room's floor.
        int localY = zoneFloor - rows - 2 - TestLayers.worldY(1, 0);
        BlockPos target = prepare(two, 1, X + 40, localY, rock);
        awaitBlock(context, target, rock);
        hold(two, new ItemStack(Items.IRON_PICKAXE));
        int expected = (int) Math.ceil(7.5 * (1 << DOUBLINGS));
        EvidencePins.attackHeld = true;
        int ticks = mine(context, target, rock, expected * 3, true, true);
        EvidencePins.attackHeld = false;
        require(
                ticks >= expected * 3 / 4,
                "an iron pick broke Stone Benches rock " + rows + " rows down after " + ticks + " ticks, not about "
                        + expected);
        requireGone(context, two, 1, target, rock, "slowed rock mined with an iron pick");

        Block crust = LayerBlocks.BREACH_CRUST;
        BlockPos crusted = prepare(two, 1, X + 80, 80, crust);
        awaitBlock(context, crusted, crust);
        EvidencePins.attackHeld = true;
        mine(context, crusted, crust, REFUSED_TICKS, false, false);
        EvidencePins.attackHeld = false;
        requireStands(context, two, 1, crusted, crust, "crust mined with an iron pick");
    }
}
