package io.github.pkeppeler.deepcharter.charter;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.economy.Income;
import io.github.pkeppeler.deepcharter.economy.Payment;
import io.github.pkeppeler.deepcharter.economy.Price;
import io.github.pkeppeler.deepcharter.economy.Refund;
import io.github.pkeppeler.deepcharter.playlog.PlayLog;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import net.minecraft.core.UUIDUtil;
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
 * Nothing moves money between charters. The money verbs take an {@link Income} or a {@link Price}, which only an entry
 * of the economy makes, and are this package's: the rest of the mod pays through {@link Charters} (ADR 0229).
 *
 * <p>The saved form has a {@link #VERSION}. Data of another version loads as unreadable, is written back unchanged, and every
 * use of it throws, so a newer world is never overwritten by an older build.
 */
public final class CharterData extends SavedData {
    /**
     * 6 adds the removals a player is still to be told of (#2213). 5 adds what it owes the Company (#2196). 4 adds
     * whether a charter is open, joined without approval (#2197). 3 adds whether its outposts are open to other
     * charters (#752). 2 adds its former members (#168). Versions 1 to 5 are still read: their charters start with no
     * former members (before 2), with their outposts closed (before 3) and asking for approval, and no removal waits to
     * be told (before 6).
     */
    public static final int VERSION = 6;

    private static final int FIRST_VERSION = 1;
    private static final int SECOND_VERSION = 2;
    private static final int THIRD_VERSION = 3;
    private static final int FOURTH_VERSION = 4;
    private static final int FIFTH_VERSION = 5;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "charters");
    private static final MapCodec<Body> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    Charter.CODEC.listOf().fieldOf("charters").forGetter(Body::charters),
                    // Absent before version 6: nobody had been removed.
                    Removal.CODEC
                            .listOf()
                            .optionalFieldOf("removals", List.of())
                            .forGetter(Body::removals))
            .apply(instance, Body::new));
    // Older versions have the same body minus the fields added since ("former_members", "outposts_shared", "open",
    // "debt", "removals"): each reads as empty or false, so the one body codec reads them all.
    private static final Codec<Versioned<Body>> VERSIONED_CODEC = Versioned.codec(
            VERSION,
            BODY,
            Map.of(
                    FIRST_VERSION,
                    BODY,
                    SECOND_VERSION,
                    BODY,
                    THIRD_VERSION,
                    BODY,
                    FOURTH_VERSION,
                    BODY,
                    FIFTH_VERSION,
                    BODY));

    /** The codec of the saved data, which never fails to decode. */
    public static final Codec<CharterData> CODEC = VERSIONED_CODEC.xmap(CharterData::new, CharterData::versioned);
    // Datafixer type: vanilla applies it to saved data it reads. Our data has a version of its own, so the vanilla
    // fixers find nothing to fix.
    public static final SavedDataType<CharterData> TYPE =
            new SavedDataType<>(ID, CharterData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Saved> state;

    /**
     * A player removed from a charter while they were away, who has not been told yet.
     *
     * @param player who was removed
     * @param charter the charter they were removed from
     * @param director who removed them
     */
    public record Removal(UUID player, CharterId charter, UUID director) {
        static final Codec<Removal> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.CODEC.fieldOf("player").forGetter(Removal::player),
                        CharterId.CODEC.fieldOf("charter").forGetter(Removal::charter),
                        UUIDUtil.CODEC.fieldOf("director").forGetter(Removal::director))
                .apply(instance, Removal::new));
    }

    private record Body(List<Charter> charters, List<Removal> removals) {}

    /** The live form: charters by id, and the untold removals by player. */
    private record Saved(Map<CharterId, Charter> charters, Map<UUID, Removal> removals) {}

    public CharterData() {
        this.state = SavedState.fresh(ID, VERSION, new Saved(new LinkedHashMap<>(), new LinkedHashMap<>()));
    }

    private CharterData(Versioned<Body> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, body -> {
            Map<CharterId, Charter> byId = new LinkedHashMap<>();
            body.charters().forEach(charter -> byId.put(charter.id(), charter));
            Map<UUID, Removal> byPlayer = new LinkedHashMap<>();
            body.removals().forEach(removal -> byPlayer.put(removal.player(), removal));
            return new Saved(byId, byPlayer);
        });
    }

    /** The world's charters. Call on the server thread. */
    public static CharterData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    private Versioned<Body> versioned() {
        return state.versioned(saved -> new Body(
                List.copyOf(saved.charters().values()),
                List.copyOf(saved.removals().values())));
    }

    private Map<CharterId, Charter> readable() {
        return state.orThrow().charters();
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

    /**
     * The Director of {@code director}'s charter takes {@code target} off its crew, which changes what {@link #leave}
     * would. Only the Director may, and only a crew member: never themselves, and an applicant is turned down instead.
     */
    public Optional<CharterRefusal> remove(UUID director, UUID target) {
        Optional<Charter> charter = charterOf(director).filter(found -> found.isDirector(director));
        if (charter.isEmpty()) {
            return Optional.of(CharterRefusal.NOT_THE_DIRECTOR);
        }
        if (!charter.get().crew().contains(target)) {
            return Optional.of(CharterRefusal.NOT_YOUR_CREW);
        }
        replace(charter.get().withoutPlayer(target));
        return Optional.empty();
    }

    /** Keeps a removal to be told when its player next joins; a later one for the same player takes its place. */
    void noteRemoval(Removal removal) {
        state.orThrow().removals().put(removal.player(), removal);
        setDirty();
    }

    /** The removal {@code player} is still to be told of, which is forgotten here: it is told once. */
    Optional<Removal> takeRemoval(UUID player) {
        Removal removal = state.orThrow().removals().remove(player);
        if (removal != null) {
            setDirty();
        }
        return Optional.ofNullable(removal);
    }

    /**
     * Adds {@code income}, which must be positive, to the account. A deposit that would pass {@code Long.MAX_VALUE} is
     * refused.
     */
    Optional<CharterRefusal> deposit(CharterId id, Income income) {
        return credit(id, income);
    }

    /** Gives {@code refund} back to the account, under the rules of {@link #deposit}. */
    Optional<CharterRefusal> refund(CharterId id, Refund refund) {
        return credit(id, refund);
    }

    private Optional<CharterRefusal> credit(CharterId id, Payment payment) {
        long amount = payment.dollars();
        if (amount <= 0) {
            return Optional.of(CharterRefusal.INVALID_AMOUNT);
        }
        Optional<Charter> charter = find(id);
        if (charter.isPresent() && charter.get().account() > Long.MAX_VALUE - amount) {
            return Optional.of(CharterRefusal.ACCOUNT_FULL);
        }
        return move(id, payment, found -> found.withAccount(found.account() + amount));
    }

    /**
     * Takes {@code price}, which must be positive, from the account. The account never goes negative: an overdraft is
     * refused.
     */
    Optional<CharterRefusal> spend(CharterId id, Price price) {
        long amount = price.dollars();
        if (amount <= 0) {
            return Optional.of(CharterRefusal.INVALID_AMOUNT);
        }
        Optional<Charter> charter = find(id);
        if (charter.isPresent() && charter.get().account() < amount) {
            return Optional.of(CharterRefusal.INSUFFICIENT_FUNDS);
        }
        return move(id, price, found -> found.withAccount(found.account() - amount));
    }

    /**
     * Takes {@code price}, which must be positive, from the account, and puts what the account cannot cover on the
     * charter's debt to the Company (#2196). Never refused for want of money.
     */
    Optional<CharterRefusal> spendOnDebt(CharterId id, Price price) {
        long amount = price.dollars();
        if (amount <= 0) {
            return Optional.of(CharterRefusal.INVALID_AMOUNT);
        }
        return move(id, price, found -> {
            long paid = Math.min(found.account(), amount);
            return found.withAccount(found.account() - paid).withDebt(Math.addExact(found.debt(), amount - paid));
        });
    }

    /** Adds {@code price}, which must be positive, to the charter's debt, and leaves its account alone (#2196). */
    Optional<CharterRefusal> borrow(CharterId id, Price price) {
        long amount = price.dollars();
        if (amount <= 0) {
            return Optional.of(CharterRefusal.INVALID_AMOUNT);
        }
        return move(id, price, found -> found.withDebt(Math.addExact(found.debt(), amount)));
    }

    /**
     * Credits a sale for {@code income}, which must be positive, to the debt and the account as {@link SaleSplit}
     * divides it.
     */
    Optional<CharterRefusal> sell(CharterId id, Income income) {
        long amount = income.dollars();
        if (amount <= 0) {
            return Optional.of(CharterRefusal.INVALID_AMOUNT);
        }
        Optional<Charter> charter = find(id);
        if (charter.isPresent()
                && charter.get().account()
                        > Long.MAX_VALUE
                                - SaleSplit.of(amount, charter.get().debt()).toAccount()) {
            return Optional.of(CharterRefusal.ACCOUNT_FULL);
        }
        return move(id, income, found -> {
            SaleSplit split = SaleSplit.of(amount, found.debt());
            return found.withAccount(found.account() + split.toAccount()).withDebt(split.stillOwed());
        });
    }

    /**
     * Every verb moves money through here, which writes the play log's line (#2350): no listener has
     * to hear of it, and none can be left out.
     */
    private Optional<CharterRefusal> move(CharterId id, Payment payment, UnaryOperator<Charter> change) {
        Optional<Charter> before = find(id);
        Optional<CharterRefusal> refusal = change(id, change);
        if (refusal.isEmpty()) {
            Charter was = before.orElseThrow();
            Charter is = find(id).orElseThrow();
            PlayLog.accountMoved(
                    payment, is.account(), is.debt(), is.account() - was.account(), is.debt() - was.debt());
        }
        return refusal;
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
