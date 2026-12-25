package io.github.pkeppeler.deepcharter.charter;

import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What one player's client knows of their charter. It has no player's UUID: a client learns names and totals, not who
 * else is online.
 *
 * @param row      the holder of this charter's own row on the accounts sidebar, so a client can tell whether its money
 *                 is on screen there (#2266)
 * @param director true when the viewing player is the Director
 * @param people   the Director and crew, counted
 * @param id       the charter's id, which a part is stamped with, so a part's tooltip can say whether it is theirs
 */
public record CharterView(
        String name,
        long balance,
        long debt,
        int deepestPoint,
        boolean director,
        int people,
        String row,
        CharterId id) {
    public static final StreamCodec<ByteBuf, CharterView> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            CharterView::name,
            ByteBufCodecs.VAR_LONG,
            CharterView::balance,
            ByteBufCodecs.VAR_LONG,
            CharterView::debt,
            ByteBufCodecs.VAR_INT,
            CharterView::deepestPoint,
            ByteBufCodecs.BOOL,
            CharterView::director,
            ByteBufCodecs.VAR_INT,
            CharterView::people,
            ByteBufCodecs.STRING_UTF8,
            CharterView::row,
            CharterId.STREAM_CODEC,
            CharterView::id,
            CharterView::new);

    public static CharterView of(Charter charter, UUID viewer) {
        return new CharterView(
                charter.name(),
                charter.account(),
                charter.debt(),
                charter.deepestPoint(),
                charter.isDirector(viewer),
                charter.roster().size(),
                CharterSidebar.holder(charter).getScoreboardName(),
                charter.id());
    }
}
