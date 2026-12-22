package io.github.pkeppeler.deepcharter.charter.terminal;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What the contract screen needs to know about one player, as the server sees it now. It has names and no UUIDs: a client
 * learns who applied, never who is online (see {@code CharterView}).
 *
 * @param role       where the player stands with the charters
 * @param charter    the charter the player is on or applied to, empty for {@link Role#NONE}
 * @param charters   for {@link Role#NONE}: the charters that can be joined, at most {@link
 *                   ContractTerminalTuning#listedRows()}
 * @param charterCount every charter that can be joined, so a screen can say that more exist than it lists
 * @param revivable  for {@link Role#NONE}: the dormant charters the player was once a member of and may revive, at most
 *                   {@link ContractTerminalTuning#revivableRows()}
 * @param revivableCount every such charter, listed or not
 * @param applicants for {@link Role#DIRECTOR}: the names of the players waiting for an answer, at most {@link
 *                   ContractTerminalTuning#applicantRows()}
 * @param applicantCount every application waiting, listed or not
 * @param outpostsShared for a Director or crew member: whether the charter's outposts are open to other charters; false otherwise
 * @param open       for a Director or crew member: whether a player joins the charter without approval; false otherwise
 * @param notice     the translation key of the refusal the last request met, or empty
 */
public record ContractState(
        Role role,
        String charter,
        List<Listing> charters,
        int charterCount,
        List<String> revivable,
        int revivableCount,
        List<String> applicants,
        int applicantCount,
        boolean outpostsShared,
        boolean open,
        Optional<String> notice) {
    /** Longest name or key sent: a player name is at most 16 characters, and a charter name is capped by {@code CharterTuning}. */
    private static final int MAX_TEXT = 128;

    private static final int MAX_LIST = 64;

    public enum Role {
        /** On no charter and no application open. */
        NONE,
        /** Has applied and waits. */
        APPLICANT,
        /** On the roster, not the Director. */
        CREW,
        DIRECTOR
    }

    /**
     * A charter a player can join.
     *
     * @param open true when one press joins it, false when the press files an application
     */
    public record Listing(String name, boolean open) {
        static final StreamCodec<ByteBuf, Listing> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(MAX_TEXT), Listing::name, ByteBufCodecs.BOOL, Listing::open, Listing::new);
    }

    public static final StreamCodec<ByteBuf, ContractState> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.idMapper(ContractState::roleAt, Role::ordinal),
            ContractState::role,
            ByteBufCodecs.stringUtf8(MAX_TEXT),
            ContractState::charter,
            Listing.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_LIST)),
            ContractState::charters,
            ByteBufCodecs.VAR_INT,
            ContractState::charterCount,
            ByteBufCodecs.stringUtf8(MAX_TEXT).apply(ByteBufCodecs.list(MAX_LIST)),
            ContractState::revivable,
            ByteBufCodecs.VAR_INT,
            ContractState::revivableCount,
            ByteBufCodecs.stringUtf8(MAX_TEXT).apply(ByteBufCodecs.list(MAX_LIST)),
            ContractState::applicants,
            ByteBufCodecs.VAR_INT,
            ContractState::applicantCount,
            ByteBufCodecs.BOOL,
            ContractState::outpostsShared,
            ByteBufCodecs.BOOL,
            ContractState::open,
            ByteBufCodecs.optional(ByteBufCodecs.stringUtf8(MAX_TEXT)),
            ContractState::notice,
            ContractState::new);

    private static Role roleAt(int ordinal) {
        if (ordinal < 0 || ordinal >= Role.values().length) {
            throw new DecoderException("unknown contract role " + ordinal);
        }
        return Role.values()[ordinal];
    }

    public ContractState {
        if (charterCount < charters.size() || revivableCount < revivable.size() || applicantCount < applicants.size()) {
            throw new IllegalArgumentException("a total cannot be below the names listed");
        }
        charters = List.copyOf(charters);
        revivable = List.copyOf(revivable);
        applicants = List.copyOf(applicants);
    }

    public ContractState withNotice(String key) {
        return new ContractState(
                role,
                charter,
                charters,
                charterCount,
                revivable,
                revivableCount,
                applicants,
                applicantCount,
                outpostsShared,
                open,
                Optional.of(key));
    }
}
