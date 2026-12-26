package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.WorldLoadWait;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Client GameTest for #277: a world load is waited on by {@link WorldLoadWait} on the wall clock, not by Fabric's 1200-tick loop.
 * The mixin that swaps them fails the launch if it cannot apply, and this test fails if it applied but a world load did not reach it.
 *
 * <p>Before its world it also plants each way of building an item stack too early, and fails unless
 * {@code WorldBeforeItems} refuses it and names the rule (#1200).
 */
public class WorldLoadWaitClientTest implements FabricClientGameTest {
    private static final String STATIC_INITIALIZER = refusal(() -> new ItemStack(Items.DIRT));
    private final String fieldInitializer = refusal(() -> new ItemStack(Items.DIRT));

    /** A class that is first reached late, as a helper's constant is. */
    private static final class LateHolder {
        static final ItemStack STACK = new ItemStack(Items.DIRT);
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        String beforeTheStartLine = refusal(() -> new ItemStack(Items.DIRT));
        ClientTestLog.start(this);
        requireRefused("a static initializer", STATIC_INITIALIZER);
        requireRefused("a field initializer", fieldInitializer);
        requireRefused("runTest before ClientTestLog.start", beforeTheStartLine);
        requireRefused("a helper's static initializer", refusal(() -> LateHolder.STACK));
        requireRefused("the gametest thread", refusal(Items.DIRT::getDefaultInstance));
        context.runOnClient(client -> requireRefused("the client thread", refusal(() -> new ItemStack(Items.DIRT))));
        int before = WorldLoadWait.waits();
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the client in the world", client -> client.player != null && client.level != null);
            require(
                    WorldLoadWait.waits() == before + 1,
                    "the world load did not go through WorldLoadWait: Fabric's tick loop ran instead (waits " + before
                            + " then " + WorldLoadWait.waits() + ")");
            String inLevel = context.computeOnClient(WorldLoadWait::stage);
            require(
                    inLevel.startsWith("an unexpected stage"),
                    "with the level up and no loading screen, the stage should be the unexpected one, was: " + inLevel);
        }
        String noLevel = context.computeOnClient(WorldLoadWait::stage);
        require(noLevel.startsWith("no level yet"), "with no level, the stage should be no level yet, was: " + noLevel);
    }

    /** What building the stack threw, as text with its cause, or "nothing" when it was built. */
    private static String refusal(Supplier<ItemStack> build) {
        try {
            var _ = build.get();
            return "nothing";
        } catch (IllegalStateException refused) {
            return String.valueOf(refused.getMessage());
        } catch (ExceptionInInitializerError refused) {
            return String.valueOf(refused.getCause());
        }
    }

    private static void requireRefused(String where, String thrown) {
        require(
                thrown.contains("before it has joined a world"),
                "an item stack built in " + where + " was not refused by the rule: " + thrown);
    }
}
