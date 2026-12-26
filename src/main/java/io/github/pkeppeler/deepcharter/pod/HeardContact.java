package io.github.pkeppeler.deepcharter.pod;

import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

/**
 * One thing the passive listener heard (#1028): what it is, where it was and how far from the pod, and when it was last
 * heard. The navigator's scope shows only where; the kind is kept for a part that reads the listener ({@link
 * PodListening#heard}), such as #1878's fossil sensor, which shows it.
 *
 * @param id             the creature's UUID, so a creature heard again updates its contact instead of adding one
 * @param kind           what kind of creature it is: its entity type's id, or an id of its own for one that is no
 *                       entity (the Hush)
 * @param pos            its block when it was last heard
 * @param distanceBlocks how far its feet were from the pod then, in blocks
 * @param heardAt        the game time it was last heard
 */
public record HeardContact(UUID id, Identifier kind, BlockPos pos, float distanceBlocks, long heardAt) {
    public static final StreamCodec<ByteBuf, HeardContact> STREAM = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC,
            HeardContact::id,
            Identifier.STREAM_CODEC,
            HeardContact::kind,
            BlockPos.STREAM_CODEC,
            HeardContact::pos,
            ByteBufCodecs.FLOAT,
            HeardContact::distanceBlocks,
            ByteBufCodecs.VAR_LONG,
            HeardContact::heardAt,
            HeardContact::new);
}
