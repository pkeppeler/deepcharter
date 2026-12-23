package io.github.pkeppeler.deepcharter.charter.terminal;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What the contract screen needs to know about one player, as the server sees it now. It names players and, but for a Director's
 * crew, carries no UUIDs: a client learns who applied, never who is online (see {@code CharterView}).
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
 * @param crew       for {@link Role#DIRECTOR}: the crew, and the removal waiting for its second press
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
        Optional<String> notice,
        Crew crew) {
    /** How long a first press on a removal stays armed for the second, in ticks: thirty seconds. */
    public static final int ARM_WINDOW_TICKS = 600;

    /** How long after the first press a second one is ignored, so a double click removes nobody. */
    public static final int CONFIRM_DELAY_TICKS = 30;

    /** Longest name or key sent: a player name is at most 16 characters, and a charter name is capped by {@code CharterTuning}. */
    private static final int MAX_TEXT = 128;

    private static final int MAX_LIST = 64;

    /** The most crew names sent: far past any server's player count, and the screen scrolls. */
    private static final int MAX_CREW = 1024;

    /**
     * A Director's crew.
     *
     * @param members the crew, longest-serving first; not the Director
     * @param armed the removal a first press asked for, empty when none is armed
     * @param armedTicksLeft the ticks left for the confirming press, 0 when none is armed
     */
    public record Crew(List<Member> members, Optional<Armed> armed, int armedTicksLeft) {
        public static final Crew NONE = new Crew(List.of(), Optional.empty(), 0);

        static final StreamCodec<ByteBuf, Crew> STREAM_CODEC = StreamCodec.composite(
                Member.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_CREW)),
                Crew::members,
                ByteBufCodecs.optional(Armed.STREAM_CODEC),
                Crew::armed,
                ByteBufCodecs.VAR_INT,
                Crew::armedTicksLeft,
                Crew::new);

        public Crew {
            members = List.copyOf(members);
            if (armedTicksLeft < 0 || armed.isPresent() != armedTicksLeft > 0) {
                throw new IllegalArgumentException(
                        "an armed removal and its ticks left go together, got " + armed + " and " + armedTicksLeft);
            }
        }
    }

    /**
     * A crew member. The one place this state carries a player's id: a removal names its target by it, since two may
     * share a name.
     */
    public record Member(UUID id, String name) {
        static final StreamCodec<ByteBuf, Member> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Member::id, ByteBufCodecs.stringUtf8(MAX_TEXT), Member::name, Member::new);
    }

    /**
     * The removal that waits for its confirming press.
     *
     * @param hasMole true when the member holds a Mole, which goes with them
     */
    public record Armed(UUID id, boolean hasMole) {
        static final StreamCodec<ByteBuf, Armed> STREAM_CODEC =
                StreamCodec.composite(UUIDUtil.STREAM_CODEC, Armed::id, ByteBufCodecs.BOOL, Armed::hasMole, Armed::new);
    }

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
            Crew.STREAM_CODEC,
            ContractState::crew,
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
                Optional.of(key),
                crew);
    }
}
