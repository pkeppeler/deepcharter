package io.github.pkeppeler.deepcharter.charter;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Every charter of the world, saved with it. Holds the rules: who may found, apply, approve, leave and spend. It only changes
 * and saves state. {@link Charters} is what the rest of the mod calls, and it adds events and client sync.
 *
 * <p>Every operation returns the reason it was refused, or empty when it was done. A refusal changes nothing.
 *
 * <p>A player is on at most one charter, or has at most one application, never both. Charter names are unique, ignoring case.
 * Nothing moves money between charters.
 *
 * <p>The saved form has a {@link #VERSION}. Data of another version loads as unreadable, is written back unchanged, and every
 * use of it throws, so a newer world is never overwritten by an older build.
 */
public final class CharterData extends SavedData {
    /**
     * 5 adds what it owes the Company (#2196). 4 adds whether a charter is open, joined without approval (#2197). 3
     * adds whether its outposts are open to other charters (#752). 2 adds its former members (#168). Versions 1 to 4
     * are still read: their charters start with no former members (before 2), with their outposts closed (before 3) and
     * asking for approval.
     */
    public static final int VERSION = 5;

    private static final int FIRST_VERSION = 1;
    private static final int SECOND_VERSION = 2;
    private static final int THIRD_VERSION = 3;
    private static final int FOURTH_VERSION = 4;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "charters");
    private static final MapCodec<List<Charter>> BODY = Charter.CODEC.listOf().fieldOf("charters");
    // Older versions have the same body minus the fields added since ("former_members", "outposts_shared", "open",
    // "debt"): Charter.CODEC reads each as empty or false, so the one body codec reads them all.
    private static final Codec<Versioned<List<Charter>>> VERSIONED_CODEC = Versioned.codec(
            VERSION,
            BODY,
            Map.of(FIRST_VERSION, BODY, SECOND_VERSION, BODY, THIRD_VERSION, BODY, FOURTH_VERSION, BODY));

    /** The codec of the saved data, which never fails to decode. */
    public static final Codec<CharterData> CODEC = VERSIONED_CODEC.xmap(CharterData::new, CharterData::versioned);
    // Datafixer type: vanilla applies it to saved data it reads. Our data has a version of its own, so the vanilla
    // fixers find nothing to fix.
    public static final SavedDataType<CharterData> TYPE =
            new SavedDataType<>(ID, CharterData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Map<CharterId, Charter>> state;

    public CharterData() {
        this.state = SavedState.fresh(ID, VERSION, new LinkedHashMap<>());
    }

    private CharterData(Versioned<List<Charter>> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, charters -> {
            Map<CharterId, Charter> byId = new LinkedHashMap<>();
            charters.forEach(charter -> byId.put(charter.id(), charter));
            return byId;
        });
    }

    /** The world's charters. Call on the server thread. */
    public static CharterData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    private Versioned<List<Charter>> versioned() {
        return state.versioned(charters -> List.copyOf(charters.values()));
    }

    private Map<CharterId, Charter> readable() {
        return state.orThrow();
    }

    /** False (logged once) when the saved charters are of a version this build cannot read: every other method then throws. */
    public boolean isReadable() {
        return state.isReadable();
    }

    public Collection<Charter> all() {
        return List.copyOf(readable().values());
    }

    public Optional<Charter> find(CharterId id) {
        return Optional.ofNullable(readable().get(id));
    }

    public Optional<Charter> findByName(String name) {
        String wanted = name.strip();
        return readable().values().stream()
                .filter(charter -> charter.name().equalsIgnoreCase(wanted))
                .findFirst();
    }

    /** The charter {@code player} is on, as Director or crew. */
    public Optional<Charter> charterOf(UUID player) {
        return readable().values().stream()
                .filter(charter -> charter.onRoster(player))
                .findFirst();
    }

    /** The charter {@code player} has applied to, if any. */
    public Optional<Charter> applicationOf(UUID player) {
        return readable().values().stream()
                .filter(charter -> charter.applications().contains(player))
                .findFirst();
    }

    /** {@code founder} founds a charter named {@code name} and becomes its Director. */
    public Optional<CharterRefusal> found(UUID founder, String name, CharterId id) {
        String trimmed = name.strip();
        if (trimmed.isEmpty() || trimmed.length() > CharterTuning.DEFAULT.maxNameLength()) {
            return Optional.of(CharterRefusal.INVALID_NAME);
        }
        if (find(id).isPresent()) {
            throw new IllegalArgumentException("a charter with id " + id + " already exists; found with a fresh id");
        }
        if (charterOf(founder).isPresent() || applicationOf(founder).isPresent()) {
            return Optional.of(CharterRefusal.ALREADY_ON_A_CHARTER);
        }
        if (findByName(trimmed).isPresent()) {
            return Optional.of(CharterRefusal.NAME_TAKEN);
        }
        readable().put(id, Charter.founded(id, trimmed, founder));
        setDirty();
        return Optional.empty();
    }

    /**
     * {@code player} asks to join charter {@code id}: an open charter signs them on as its newest crew member, any
     * other takes an application. The charter's setting is read here, so no caller decides it.
     */
    public Optional<CharterRefusal> signOn(UUID player, CharterId id) {
        Optional<CharterRefusal> refusal = apply(player, id);
        if (refusal.isEmpty()) {
            Charter applied = find(id).orElseThrow();
            if (applied.open()) {
                replace(applied.withNewCrew(player));
            }
        }
        return refusal;
    }

    /**
     * Files {@code applicant}'s application to charter {@code id}, which the Director approves or denies. A player's
     * own request goes through {@link #signOn}, which an open charter answers at once.
     */
    public Optional<CharterRefusal> apply(UUID applicant, CharterId id) {
        Optional<Charter> charter = find(id);
        if (charter.isEmpty()) {
            return Optional.of(CharterRefusal.NO_SUCH_CHARTER);
        }
        if (charter.get().dormant()) {
            return Optional.of(CharterRefusal.CHARTER_DORMANT);
        }
        if (charterOf(applicant).isPresent()) {
            return Optional.of(CharterRefusal.ALREADY_ON_A_CHARTER);
        }
        if (applicationOf(applicant).isPresent()) {
            return Optional.of(CharterRefusal.ALREADY_APPLIED);
        }
        replace(charter.get().withApplication(applicant));
        return Optional.empty();
    }

    /**
     * {@code player} revives the dormant charter {@code id} and becomes its Director. Only a former member may (ADR 0026); anyone else
     * is refused. Its name, account and deepest point are kept.
     */
    public Optional<CharterRefusal> revive(UUID player, CharterId id) {
        return revive(player, id, false);
    }

    /**
     * As {@link #revive}, for an operator: any player may revive. It is for a charter that went dormant before former members were
     * kept (saved version 1), and for support. Only the operator command calls it.
     */
    public Optional<CharterRefusal> reviveAsOperator(UUID player, CharterId id) {
        return revive(player, id, true);
    }

    private Optional<CharterRefusal> revive(UUID player, CharterId id, boolean operator) {
        Optional<Charter> charter = find(id);
        if (charter.isEmpty()) {
            return Optional.of(CharterRefusal.NO_SUCH_CHARTER);
        }
        if (!charter.get().dormant()) {
            return Optional.of(CharterRefusal.NOT_DORMANT);
        }
        if (charterOf(player).isPresent() || applicationOf(player).isPresent()) {
            return Optional.of(CharterRefusal.ALREADY_ON_A_CHARTER);
        }
        if (!operator && !charter.get().formerMember(player)) {
            return Optional.of(CharterRefusal.NOT_A_FORMER_MEMBER);
        }
        replace(charter.get().revivedBy(player));
        return Optional.empty();
    }

    /** The Director signs {@code applicant} on as the newest crew member. */
    public Optional<CharterRefusal> approve(UUID director, UUID applicant) {
        return decide(director, applicant, charter -> charter.withNewCrew(applicant));
    }

    /** The Director turns {@code applicant} down. */
    public Optional<CharterRefusal> deny(UUID director, UUID applicant) {
        return decide(director, applicant, charter -> charter.withoutApplication(applicant));
    }

    /**
     * {@code player} leaves their charter, or withdraws their application. A leaving Director hands over to the
     * longest-serving crew member, and the last person leaving makes the charter dormant.
     */
    public Optional<CharterRefusal> leave(UUID player) {
        Optional<Charter> charter = charterOf(player);
        if (charter.isPresent()) {
            // The last member of a charter that owes cannot walk away from the debt (#2196).
            if (charter.get().debt() > 0 && charter.get().roster().size() == 1) {
                return Optional.of(CharterRefusal.OWES_DEBT);
            }
            replace(charter.get().withoutPlayer(player));
            return Optional.empty();
        }
        Optional<Charter> applied = applicationOf(player);
        if (applied.isPresent()) {
            replace(applied.get().withoutApplication(player));
            return Optional.empty();
        }
        return Optional.of(CharterRefusal.NOT_ON_A_CHARTER);
    }

    /** Adds {@code amount}, which must be positive, to the account. A deposit that would pass {@code Long.MAX_VALUE} is refused. */
    public Optional<CharterRefusal> deposit(CharterId id, long amount) {
        if (amount <= 0) {
            return Optional.of(CharterRefusal.INVALID_AMOUNT);
        }
        Optional<Charter> charter = find(id);
        if (charter.isPresent() && charter.get().account() > Long.MAX_VALUE - amount) {
            return Optional.of(CharterRefusal.ACCOUNT_FULL);
        }
        return change(id, found -> found.withAccount(found.account() + amount));
    }

    /** Takes {@code amount}, which must be positive, from the account. The account never goes negative: an overdraft is refused. */
    public Optional<CharterRefusal> spend(CharterId id, long amount) {
        if (amount <= 0) {
            return Optional.of(CharterRefusal.INVALID_AMOUNT);
        }
        Optional<Charter> charter = find(id);
        if (charter.isPresent() && charter.get().account() < amount) {
            return Optional.of(CharterRefusal.INSUFFICIENT_FUNDS);
        }
        return change(id, found -> found.withAccount(found.account() - amount));
    }

    /**
     * Takes {@code amount}, which must be positive, from the account, and puts what the account cannot cover on the
     * charter's debt to the Company (#2196). Never refused for want of money.
     */
    public Optional<CharterRefusal> spendOnDebt(CharterId id, long amount) {
        if (amount <= 0) {
            return Optional.of(CharterRefusal.INVALID_AMOUNT);
        }
        return change(id, found -> {
            long paid = Math.min(found.account(), amount);
            return found.withAccount(found.account() - paid).withDebt(Math.addExact(found.debt(), amount - paid));
        });
    }

    /** Adds {@code amount}, which must be positive, to the charter's debt, and leaves its account alone (#2196). */
    public Optional<CharterRefusal> borrow(CharterId id, long amount) {
        if (amount <= 0) {
            return Optional.of(CharterRefusal.INVALID_AMOUNT);
        }
        return change(id, found -> found.withDebt(Math.addExact(found.debt(), amount)));
    }

    /**
     * Credits a sale of {@code amount}, which must be positive: half of it, rounded up, pays the debt until the debt is
     * clear, and the rest goes to the account.
     */
    public Optional<CharterRefusal> sell(CharterId id, long amount) {
        return creditPayingDebt(id, amount, (amount + 1) / 2);
    }

    private Optional<CharterRefusal> creditPayingDebt(CharterId id, long amount, long mostToDebt) {
        if (amount <= 0) {
            return Optional.of(CharterRefusal.INVALID_AMOUNT);
        }
        Optional<Charter> charter = find(id);
        if (charter.isPresent()) {
            long toAccount = amount - Math.min(charter.get().debt(), mostToDebt);
            if (charter.get().account() > Long.MAX_VALUE - toAccount) {
                return Optional.of(CharterRefusal.ACCOUNT_FULL);
            }
        }
        return change(id, found -> {
            long toDebt = Math.min(found.debt(), mostToDebt);
            return found.withAccount(found.account() + amount - toDebt).withDebt(found.debt() - toDebt);
        });
    }

    /** Raises the deepest point to {@code depth} if that is deeper than the record. A shallower depth changes nothing. */
    public Optional<CharterRefusal> recordDeepestPoint(CharterId id, int depth) {
        if (depth < 0) {
            return Optional.of(CharterRefusal.INVALID_AMOUNT);
        }
        return change(id, charter -> depth > charter.deepestPoint() ? charter.withDeepestPoint(depth) : charter);
    }

    /** The Director of {@code director}'s charter opens its outposts to other charters, or closes them again. Only the Director may. */
    public Optional<CharterRefusal> setOutpostsShared(UUID director, boolean shared) {
        Optional<Charter> charter = charterOf(director).filter(found -> found.isDirector(director));
        if (charter.isEmpty()) {
            return Optional.of(CharterRefusal.NOT_THE_DIRECTOR);
        }
        replace(charter.get().withOutpostsShared(shared));
        return Optional.empty();
    }

    /**
     * The Director of {@code director}'s charter turns approval off ({@code open}) or on. Only the Director may.
     * Turning it off signs on everyone already waiting, in the order they applied: they asked to join a charter that
     * now takes anyone.
     */
    public Optional<CharterRefusal> setOpen(UUID director, boolean open) {
        Optional<Charter> charter = charterOf(director).filter(found -> found.isDirector(director));
        if (charter.isEmpty()) {
            return Optional.of(CharterRefusal.NOT_THE_DIRECTOR);
        }
        Charter changed = charter.get().withOpen(open);
        if (open) {
            for (UUID applicant : charter.get().applications()) {
                changed = changed.withNewCrew(applicant);
            }
        }
        replace(changed);
        return Optional.empty();
    }

    private Optional<CharterRefusal> decide(UUID director, UUID applicant, UnaryOperator<Charter> decision) {
        Optional<Charter> charter = charterOf(director).filter(found -> found.isDirector(director));
        if (charter.isEmpty()) {
            return Optional.of(CharterRefusal.NOT_THE_DIRECTOR);
        }
        if (!charter.get().applications().contains(applicant)) {
            return Optional.of(CharterRefusal.NO_APPLICATION);
        }
        replace(decision.apply(charter.get()));
        return Optional.empty();
    }

    private Optional<CharterRefusal> change(CharterId id, UnaryOperator<Charter> change) {
        Optional<Charter> charter = find(id);
        if (charter.isEmpty()) {
            return Optional.of(CharterRefusal.NO_SUCH_CHARTER);
        }
        replace(change.apply(charter.get()));
        return Optional.empty();
    }

    private void replace(Charter charter) {
        readable().put(charter.id(), charter);
        setDirty();
    }
}
