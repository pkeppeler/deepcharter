package io.github.pkeppeler.deepcharter.charter.terminal;

import io.github.pkeppeler.deepcharter.DeepCharter;
import net.minecraft.resources.Identifier;

/** The ids of the contract terminal's actions and the key of their one argument. Plain constants, so the client screen can use them. */
public final class ContractActions {
    /** Found a charter named {@code args.name}. */
    public static final Identifier FOUND = id("charter_found");
    /** Join the charter named {@code args.name}: at once when it is open, else as an application. */
    public static final Identifier APPLY = id("charter_apply");
    /** Revive the dormant charter named {@code args.name}, as one of its former members. */
    public static final Identifier REVIVE = id("charter_revive");
    /** As Director, approve the applicant named {@code args.name}. */
    public static final Identifier APPROVE = id("charter_approve");
    /** As Director, turn down the applicant named {@code args.name}. */
    public static final Identifier DENY = id("charter_deny");
    /** As Director, ask to remove the crew member {@code args.id}: arms the removal, however often it is pressed. */
    public static final Identifier REMOVE = id("charter_remove");
    /** As Director, confirm the armed removal of {@code args.id}, a moment after it was armed. */
    public static final Identifier CONFIRM_REMOVE = id("charter_confirm_remove");
    /** Leave the charter, or withdraw the application. */
    public static final Identifier LEAVE = id("charter_leave");
    /** As Director, open the charter's outposts to other charters (SPEC section 11). */
    public static final Identifier SHARE_OUTPOSTS = id("charter_share_outposts");
    /** As Director, close the charter's outposts to other charters again. */
    public static final Identifier KEEP_OUTPOSTS = id("charter_keep_outposts");
    /** As Director, approve each player who asks to join before they are on the charter. */
    public static final Identifier REQUIRE_APPROVAL = id("charter_require_approval");
    /** As Director, turn approval off again, which signs on everyone waiting. */
    public static final Identifier OPEN_SIGNING = id("charter_open_signing");
    /** At the Haul Road's head, a crew member skips the road: they are put in town, where their Mole is issued. */
    public static final Identifier REPORT_STRAIGHT = id("charter_report_straight");
    /** The key of the name in the args of every action that takes one. */
    public static final String NAME_KEY = "name";

    /** The key of the player's id, as a string, in the args of the two removal actions: two may share a name. */
    public static final String ID_KEY = "id";

    private ContractActions() {}

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }
}
