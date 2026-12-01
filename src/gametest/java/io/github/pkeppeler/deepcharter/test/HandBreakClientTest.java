package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.layer.HandDrill;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.HandBreakChecks;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** A diamond pick, then a hand drill, at layer 2 rock ({@link HandBreakCases}). */
public class HandBreakClientTest extends HandBreakCases implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        runCases(context);
    }

    @Override
    void cases(ClientGameTestContext context, TwoPlayerServer two) {
        Block rock = Blocks.STONE;
        BlockPos target = prepare(two, 2, X, 80, rock);
        awaitBlock(context, target, rock);

        // A diamond pick cannot bite layer 2 rock: the swing refuses on the client, no crack starts, and the block
        // stands on both sides however long it swings.
        hold(two, new ItemStack(Items.DIAMOND_PICKAXE));
        EvidencePins.attackHeld = true;
        mine(context, target, rock, REFUSED_TICKS, false, false);
        require(
                HandBreakChecks.clientProgress(context) == 0.0F,
                "a diamond pick cracked layer 2 rock on the client: " + clientFacts(context, target));
        EvidencePins.attackHeld = false;
        requireStands(context, two, 2, target, rock, "layer 2 rock mined with a diamond pick");

        // The hand drill cuts it in its 8 s, and the client and the server agree the block is gone.
        hold(two, new ItemStack(RepairRegistry.item(Consumable.HAND_DRILL)));
        int expected = HandDrill.HAND_DRILL.ticksIn(2);
        EvidencePins.attackHeld = true;
        int ticks = mine(context, target, rock, expected * 2, true, true);
        EvidencePins.attackHeld = false;
        require(
                ticks >= expected * 3 / 4,
                "the hand drill broke layer 2 rock after only " + ticks + " ticks, not about " + expected);
        requireGone(context, two, 2, target, rock, "layer 2 rock cut with the hand drill");
        context.takeScreenshot("hand-drill-layer-two");
    }
}
