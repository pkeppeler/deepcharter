package io.github.pkeppeler.deepcharter.ore;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

/**
 * What weighs on a player, as the Ore/Fuel status's tooltip states it (#1952): the mass of the pack, ore and solid fuel,
 * and the mass of anything else {@link OreEncumbrance#EXTRA_MASS} adds (a Retained's grip), both in tenths of a pod
 * unit as {@link OreEncumbrance#tenths} rounds them. {@link OreEncumbrance} sets it on the tick it sets the slowdown,
 * from the same numbers, so the tooltip and the slowdown never disagree.
 *
 * @param packTenths  the pack's mass, in tenths
 * @param extraTenths the other mass, in tenths
 */
public record OreLoad(int packTenths, int extraTenths) {
    public static final int VERSION = 1;
    public static final OreLoad NONE = new OreLoad(0, 0);

    public static final StreamCodec<ByteBuf, OreLoad> STREAM = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, OreLoad::packTenths, ByteBufCodecs.VAR_INT, OreLoad::extraTenths, OreLoad::new);

    /**
     * Session only (no {@code persistent}): the next tick sets it again, so no save holds one. Synced to its own player
     * only, who is the one who reads the tooltip.
     */
    public static final AttachmentType<Versioned<OreLoad>> SHOWN = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "ore_load_shown"),
            builder -> builder.initializer(() -> Versioned.of(NONE))
                    .syncWith(Versioned.streamCodec(VERSION, STREAM), AttachmentSyncPredicate.targetOnly()));

    public OreLoad {
        if (packTenths < 0 || extraTenths < 0) {
            throw new IllegalArgumentException(
                    "a carried mass is not negative, got " + packTenths + " and " + extraTenths + " tenths");
        }
    }

    /** The whole mass, in pod units. */
    public float mass() {
        return (packTenths + extraTenths) / 10f;
    }
}
