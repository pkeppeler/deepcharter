package io.github.pkeppeler.deepcharter.test.mixin;

import io.github.pkeppeler.deepcharter.test.support.PlayerTicketGate;
import net.minecraft.server.level.Ticket;
import net.minecraft.world.level.TicketStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Skips the add of a ticket {@link PlayerTicketGate} holds back. Target: {@code TicketStorage.addTicket(long,
 * Ticket)}, at its head, which vanilla's player ticket tracker calls for each chunk it gives a ticket. Inert unless a
 * test closes a chunk. Test code only.
 */
@Mixin(value = TicketStorage.class, remap = false)
public abstract class PlayerTicketGateMixin {
    @Inject(method = "addTicket(JLnet/minecraft/server/level/Ticket;)Z", at = @At("HEAD"), cancellable = true)
    private void deepcharter$holdBack(long chunk, Ticket ticket, CallbackInfoReturnable<Boolean> cir) {
        if (PlayerTicketGate.holdBack((TicketStorage) (Object) this, chunk, ticket)) {
            cir.setReturnValue(false);
        }
    }
}
