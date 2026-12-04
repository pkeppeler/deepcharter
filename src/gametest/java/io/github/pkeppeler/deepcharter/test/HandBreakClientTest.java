package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.layer.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.layer.HandDrill;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.HandBreakChecks;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** A diamond pick, then a hand drill, at layer 2 rock ({@link HandBreakCases}). */
public class HandBreakClientTest extends HandBreakCases implements FabricClientGameTest {
    /** A hazard line the refusal echo must leave on the action bar. */
    private static final String CAVE_IN_WARN = "deepcharter.layer.cave_in_warn";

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
        // A hazard's line is on the action bar just before the swings: the refusal must not take the bar from it.
        context.runOnClient(
                client -> ClientSession.player(client).sendOverlayMessage(Component.translatable(CAVE_IN_WARN)));
        EvidencePins.attackHeld = true;
        mine(context, target, rock, REFUSED_TICKS, false, false);
        require(
                HandBreakChecks.clientProgress(context) == 0.0F,
                "a diamond pick cracked layer 2 rock on the client: " + clientFacts(context, target));
        EvidencePins.attackHeld = false;
        requireStands(context, two, 2, target, rock, "layer 2 rock mined with a diamond pick");
        String bar = context.computeOnClient(client -> {
            Component line = ((HudOverlayAccess) client.gui.hud).deepcharter$overlayMessage();
            return line != null && line.getContents() instanceof TranslatableContents translatable
                    ? translatable.getKey()
                    : String.valueOf(line);
        });
        require(
                CAVE_IN_WARN.equals(bar),
                "refused swings took the action bar from the cave-in warning: it shows " + bar);

        // The hand drill cuts it at its 8 s a block on both sides, and both agree the block is gone.
        hold(two, new ItemStack(RepairRegistry.item(Consumable.HAND_DRILL)));
        int expected = HandDrill.HAND_DRILL.ticksIn(2);
        requireAgreed(context, two, 2, target, 1.0F / expected);
        EvidencePins.attackHeld = true;
        mine(context, target, rock, expected * 3, true, true);
        EvidencePins.attackHeld = false;
        requireGone(context, two, 2, target, rock, "layer 2 rock cut with the hand drill");
        context.takeScreenshot("hand-drill-layer-two");
    }
}
