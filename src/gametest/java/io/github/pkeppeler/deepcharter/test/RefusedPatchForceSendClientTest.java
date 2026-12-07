package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.world.InteractionResult;

/**
 * A patch placed under the feet that the server refuses makes vanilla's force-send on every refusal, at its cooldown
 * rate for a player who keeps patching (#1343). The client lands on the block it predicted before the server's refusal
 * reaches it, so the line is over air the server holds: a real disagreement, which vanilla's own refusal resend
 * already corrects.
 *
 * <p>Nothing in this mod refuses a placement (#1331), and the servers we package set {@code spawn-protection=0}, so
 * this is a condition that makes the run, not the playtest's cause.
 *
 * <p>The control: the same patching with the server keeping each patch makes no line over air.
 */
public class RefusedPatchForceSendClientTest extends ForceSendRateCases implements FabricClientGameTest {
    private static final int PATCH_TICKS = 450;
    /** Lines in {@link #PATCH_TICKS} at one a cooldown. */
    private static final int LEAST_LINES = 2;
    /** Refusals in {@link #PATCH_TICKS}: about 16 in the exploration (22 in 616 ticks). */
    private static final int LEAST_REFUSALS = 8;

    private static volatile boolean refusing;
    private static final AtomicInteger REFUSALS = new AtomicInteger();

    static {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (refusing && !level.isClientSide()) {
                REFUSALS.incrementAndGet();
                return InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
    }

    @Override
    void cases(ClientGameTestContext context, TestServerContext server, int floor) {
        Window kept = window(context, server, "patch the server keeps, landing on it", PATCH_TICKS, () -> {
            patch(context);
            if (context.computeOnClient(client -> client.player != null && client.player.getY() >= floor + 0.5)) {
                // Break the patch, so the next jump patches the floor again.
                context.getInput().pressKey(options -> options.keyAttack);
                context.waitTicks(20); // tick-wait: the fall back to the floor
            }
        });
        Window refused;
        refusing = true;
        REFUSALS.set(0);
        try {
            refused = window(context, server, "patch the server refuses, landing on it", PATCH_TICKS, () -> {
                patch(context);
            });
        } finally {
            refusing = false;
        }

        require(
                kept.shots().stream().allMatch(shot -> shot.serverSupported()),
                "a line over air for a patch the server kept: " + kept);
        require(
                REFUSALS.get() >= LEAST_REFUSALS && refused.disagreements() >= REFUSALS.get() - 1,
                "not every refused patch disagreed: " + REFUSALS.get() + " refusals; " + refused);
        requireCooldownRun(refused, LEAST_LINES);
        require(
                refused.shots().stream().noneMatch(shot -> shot.serverSupported()),
                "a refused patch's line over a block the server holds: " + refused);
    }

    /**
     * A pillar jump without flight, looking down: one jump press, a block placed on the floor under the feet at the top
     * of the jump, and the landing on it. One press never toggles creative flight.
     */
    private static void patch(ClientGameTestContext context) {
        lookDown(context);
        context.getInput().holdKeyFor(options -> options.keyJump, 1);
        context.waitTicks(6); // tick-wait: the top of the jump
        context.getInput().pressKey(options -> options.keyUse);
        context.waitTicks(20); // tick-wait: the landing, on the patch or, refused, on the floor
    }
}
