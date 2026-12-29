package io.github.pkeppeler.deepcharter.test.mixin;

import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets {@code ServerLeaveClientTest} make a connection overdue, so that vanilla's own keep-alive times it out. */
@Mixin(ServerCommonPacketListenerImpl.class)
public interface KeepAliveAccess {
    @Accessor("keepAliveTime")
    void deepcharter$setKeepAliveTime(long millis);

    @Accessor("keepAlivePending")
    void deepcharter$setKeepAlivePending(boolean pending);
}
