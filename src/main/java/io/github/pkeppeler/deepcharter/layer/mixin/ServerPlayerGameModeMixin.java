package io.github.pkeppeler.deepcharter.layer.mixin;

import io.github.pkeppeler.deepcharter.layer.HandBreak;
import io.github.pkeppeler.deepcharter.layer.HandDepth;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The server's half of the hand rule ({@link HandBreak}, ADR 0131). No Fabric event reaches a tick of mining, so the
 * targets are:
 * <ul>
 *   <li>{@code ServerPlayerGameMode.tick()}, at its tail: while a pick mines rock that depth slows, the action bar
 *       line that says how much slower, on a cadence;</li>
 *   <li>{@code destroyBlock(BlockPos)}, at its head: refuses a block the held item cannot break at all. Vanilla's own
 *       STOP check already does, since the progress is 0; this covers a direct call, such as another mod's vein
 *       miner, and sends the client the block back so it shows no ghost.</li>
 * </ul>
 */
@Mixin(ServerPlayerGameMode.class)
public abstract class ServerPlayerGameModeMixin {
    @Shadow
    protected ServerLevel level;

    @Shadow
    @Final
    protected ServerPlayer player;

    @Shadow
    private boolean isDestroyingBlock;

    @Shadow
    private BlockPos destroyPos;

    @Inject(method = "tick", at = @At("TAIL"))
    private void deepcharter$slowedLine(CallbackInfo ci) {
        if (!isDestroyingBlock
                || level.getGameTime() % LayerTuning.DEFAULT.handBreak().messageTicks() != 0) {
            return;
        }
        BlockState state = level.getBlockState(destroyPos);
        if (HandBreak.slowed(player, level, destroyPos, state)) {
            // action-bar: deepcharter.layer.hand.slowed
            player.sendOverlayMessage(HandBreak.slowedLine(HandDepth.slowdown(level, destroyPos, state)));
        }
    }

    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void deepcharter$refuse(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        BlockState state = level.getBlockState(pos);
        if (HandBreak.refuses(player, level, pos, state)) {
            player.connection.send(new ClientboundBlockUpdatePacket(pos, state));
            cir.setReturnValue(false);
        }
    }
}
