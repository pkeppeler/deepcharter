package io.github.pkeppeler.deepcharter.economy;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntToLongFunction;
import net.minecraft.resources.Identifier;

/**
 * Every thing with a price in the game (#2315, ADR 0229). To add one, register it here from its feature: an enum whose
 * constants have a price registers each in its constructor, anything else is a constant of the feature's {@code
 * XPrices}. The feature's {@code XInit} then names that class in {@link #load}. The amount comes from the feature's
 * tuning.
 *
 * <p>The registry closes at the end of the mod's start-up. {@code EconomyTest} fails on a class that registers and was
 * not loaded by then, so nothing can come late in play.
 */
public final class Economy {
    private static final StackWalker CALLER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final Map<Identifier, EconomyEntry> ENTRIES = new LinkedHashMap<>();
    private static final Set<Class<?>> REGISTRARS = new LinkedHashSet<>();
    private static boolean frozen;

    private Economy() {}

    /** A sum paid whole, {@code often} at most. */
    public static Gain.Payout payout(String id, Often often, long dollars) {
        return add(new Gain.Payout(id(id), often, dollars), CALLER.getCallerClass());
    }

    /** An item a terminal buys, for {@code dollars} each. */
    public static Gain.Ware ware(String id, long dollars) {
        return add(new Gain.Ware(id(id), dollars), CALLER.getCallerClass());
    }

    /** A thing sold whole. {@code often} is how often it is worth buying: once for what is kept. */
    public static Cost.Charge charge(String id, Cost.Kind kind, Often often, long dollars) {
        return add(new Cost.Charge(id(id), kind, often, dollars), CALLER.getCallerClass());
    }

    /** A thing sold by the unit, for {@code dollars} each. */
    public static Cost.Rate rate(String id, Cost.Kind kind, long dollars) {
        return add(new Cost.Rate(id(id), kind, dollars), CALLER.getCallerClass());
    }

    /** What a loss costs, {@code at} the depth it happened, in metres. */
    public static Cost.ByDepth byDepth(String id, IntToLongFunction at) {
        return add(new Cost.ByDepth(id(id), at), CALLER.getCallerClass());
    }

    /** Loads classes that register entries, so that every price is known before the registry closes. */
    public static void load(Class<?>... registrars) {
        for (Class<?> registrar : registrars) {
            try {
                Class.forName(registrar.getName(), true, registrar.getClassLoader());
            } catch (ClassNotFoundException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
    }

    /** Closes the registry. Called once, after the last feature's init. */
    static void freeze() {
        frozen = true;
    }

    /** Every entry, in the order registered. */
    // test-seam: the balance model, which is a test, reads every entry
    public static List<EconomyEntry> entries() {
        if (!frozen) {
            throw new IllegalStateException("the economy is read before every feature has registered its prices");
        }
        return List.copyOf(ENTRIES.values());
    }

    /** The classes that registered an entry. */
    // test-seam: EconomyTest compares them with the classes that could register one
    public static Set<Class<?>> registrars() {
        return Set.copyOf(REGISTRARS);
    }

    static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path);
    }

    private static <T extends EconomyEntry> T add(T entry, Class<?> registrar) {
        if (frozen) {
            throw new IllegalStateException(registrar.getName() + " registers the price of " + entry
                    + " after start-up: name the class in Economy.load(...) in its feature's init");
        }
        if (entry.dollars() < 1) {
            throw new IllegalArgumentException(entry + " needs a price above 0, got $" + entry.dollars());
        }
        if (ENTRIES.putIfAbsent(entry.id(), entry) != null) {
            throw new IllegalArgumentException("two things with a price are called " + entry);
        }
        REGISTRARS.add(registrar);
        return entry;
    }
}
