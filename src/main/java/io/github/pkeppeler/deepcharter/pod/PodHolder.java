package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

/**
 * Whose Mole a pod is (#2196), for the label a player on foot reads off a parked pod. It is synced and not saved: the
 * hangar's records hold the truth, and the hangar sets it again on the loaded pods.
 *
 * @param player the member whose one Mole this is
 * @param name   their name, so the label reads while they are away
 */
public record PodHolder(UUID player, String name) {
    private static final StreamCodec<ByteBuf, PodHolder> STREAM = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, PodHolder::player, ByteBufCodecs.STRING_UTF8, PodHolder::name, PodHolder::new);

    public static final AttachmentType<PodHolder> TYPE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_holder"),
            builder -> builder.syncWith(STREAM, AttachmentSyncPredicate.all()));

    /** Registers the attachment. Called from {@link PodInit}. */
    static void init() {}
}
