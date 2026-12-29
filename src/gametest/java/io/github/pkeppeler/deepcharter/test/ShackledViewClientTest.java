package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * Client GameTest for the Recovery unit's shackle (#930): it stops a person and leaves their view as wide as it was,
 * where any other stop of the same size narrows it.
 */
public class ShackledViewClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext _ = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the client in the world", client -> client.player != null && client.level != null);
            context.runOnClient(client -> {
                LocalPlayer player = ClientSession.player(client);
                float free = player.getFieldOfViewModifier(true, 1f);
                float shackled = stopped(player, "recovery_shackle");
                float other = stopped(player, "test_stop");
                if (shackled != free) {
                    throw new AssertionError("a shackle turns the view from " + free + " to " + shackled);
                }
                if (other >= free) {
                    throw new AssertionError("another stop should narrow the view, it turns " + free + " to " + other);
                }
            });
        }
    }

    /** The factor of {@code player}'s field of view while the modifier {@code name} takes all their speed. */
    private static float stopped(LocalPlayer player, String name) {
        Identifier id = Identifier.fromNamespaceAndPath("deepcharter", name);
        AttributeInstance speed = Objects.requireNonNull(player.getAttribute(Attributes.MOVEMENT_SPEED));
        speed.addOrUpdateTransientModifier(
                new AttributeModifier(id, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        float factor = player.getFieldOfViewModifier(true, 1f);
        if (speed.getValue() != 0) {
            throw new AssertionError(name + " should stop them");
        }
        speed.removeModifier(id);
        return factor;
    }
}
