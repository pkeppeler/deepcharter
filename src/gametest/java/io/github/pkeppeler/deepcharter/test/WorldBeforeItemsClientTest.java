package io.github.pkeppeler.deepcharter.test;

import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Plants each way of building an item stack before a world, and fails unless the guard stops it and names the rule
 * ({@code WorldBeforeItems}, #1200). It joins no world, so it means the same alone and behind any other class.
 */
public class WorldBeforeItemsClientTest implements FabricClientGameTest {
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
        expectRefused("a static initializer", STATIC_INITIALIZER);
        expectRefused("a field initializer", fieldInitializer);
        expectRefused("runTest before ClientTestLog.start", beforeTheStartLine);
        expectRefused("a helper's static initializer", refusal(() -> LateHolder.STACK));
        expectRefused("the gametest thread", refusal(Items.DIRT::getDefaultInstance));
        context.runOnClient(client ->
                expectRefused("the client thread", refusal(() -> new ItemStack(Items.DIRT))));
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

    private static void expectRefused(String where, String thrown) {
        if (!thrown.contains("before it has joined a world")) {
            throw new AssertionError("An item stack built in " + where + " was not refused by the rule: " + thrown);
        }
    }
}
