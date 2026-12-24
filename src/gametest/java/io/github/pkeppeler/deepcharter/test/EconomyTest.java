package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.AccountChange;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterEvents;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.economy.Gain;
import io.github.pkeppeler.deepcharter.economy.Income;
import io.github.pkeppeler.deepcharter.economy.Payment;
import io.github.pkeppeler.deepcharter.economy.Price;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.fuel.FuelPrices;
import io.github.pkeppeler.deepcharter.ore.OreType;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;

/** Money moves only at the price of a registered entry (#2315, ADR 0229), and every entry is there from the start. */
public class EconomyTest {
    private static final Set<String> REGISTERS = Set.of("payout", "ware", "charge", "rate");

    /**
     * A bare number in a money verb does not compile, because no public way in takes one: not the verbs, not what makes
     * an {@link Income} or a {@link Price}, and not the saved data behind them.
     */
    @GameTest
    public void onlyAnEntryMakesMoneyAndOnlyMoneyMovesAnAccount(GameTestHelper helper) {
        for (Class<?> made : List.of(
                Income.class, Price.class, Gain.Payout.class, Gain.Ware.class, Cost.Charge.class, Cost.Rate.class)) {
            for (Constructor<?> constructor : made.getDeclaredConstructors()) {
                expect(helper, closed(constructor.getModifiers()), "%s is open to every package", constructor);
            }
        }
        for (Class<?> money : List.of(Income.class, Price.class)) {
            for (Method method : money.getDeclaredMethods()) {
                expect(
                        helper,
                        closed(method.getModifiers())
                                || Arrays.stream(method.getParameterTypes()).noneMatch(Class::isPrimitive),
                        "%s makes money of a bare number",
                        method);
            }
        }
        for (Class<?> books : List.of(Charters.class, CharterData.class)) {
            for (Method method : books.getDeclaredMethods()) {
                List<Class<?>> takes = List.of(method.getParameterTypes());
                boolean saved =
                        books == CharterData.class && (takes.contains(Income.class) || takes.contains(Price.class));
                expect(
                        helper,
                        closed(method.getModifiers()) || (!takes.contains(long.class) && !saved),
                        "%s lets another package move money with no entry",
                        method);
            }
        }
        for (Method method : Charter.class.getDeclaredMethods()) {
            expect(
                    helper,
                    closed(method.getModifiers())
                            || !List.of(method.getParameterTypes()).contains(long.class),
                    "%s lets another package write an account",
                    method);
        }
        helper.succeed();
    }

    /** Private, or its package's. */
    private static boolean closed(int modifiers) {
        return !Modifier.isPublic(modifiers) && !Modifier.isProtected(modifiers);
    }

    /**
     * A class that registers a price when it is first used in play would throw there. So each one is found in the mod's
     * own class files, the client's too, and has to have registered before the registry closed.
     */
    @GameTest
    public void everyClassThatRegistersAPriceDidSoAtStartUp(GameTestHelper helper) {
        Set<String> loaded = Economy.registrars().stream().map(Class::getName).collect(Collectors.toSet());
        Set<String> found = new TreeSet<>();
        for (Path root : FabricLoader.getInstance()
                .getModContainer(DeepCharter.MOD_ID)
                .orElseThrow()
                .getRootPaths()) {
            try (Stream<Path> files = Files.walk(root)) {
                for (Path file :
                        files.filter(path -> path.toString().endsWith(".class")).toList()) {
                    ClassModel model = ClassFile.of().parse(Files.readAllBytes(file));
                    String name = model.thisClass().asInternalName().replace('/', '.');
                    if (!name.equals(Economy.class.getName()) && registers(model)) {
                        found.add(name);
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        Set<String> late = new TreeSet<>(found);
        late.removeAll(loaded);
        expect(
                helper,
                late.isEmpty(),
                "%s register a price and nothing loads them at start-up, so the game would throw at their first use: name"
                        + " each in Economy.load(...) in its feature's init",
                late);
        expect(helper, found.equals(loaded), "the scan found %s, and %s registered", found, loaded);
        helper.succeed();
    }

    private static boolean registers(ClassModel model) {
        return StreamSupport.stream(model.constantPool().spliterator(), false)
                .anyMatch(entry -> entry instanceof MemberRefEntry member
                        && member.owner()
                                .asInternalName()
                                .equals(Economy.class.getName().replace('.', '/'))
                        && REGISTERS.contains(member.name().stringValue()));
    }

    @GameTest
    public void aPriceThatComesAfterStartUpIsRefusedAndSaysWhatToDo(GameTestHelper helper) {
        int before = Economy.entries().size();
        try {
            Economy.ware("late", 5);
        } catch (IllegalStateException refused) {
            String said = String.valueOf(refused.getMessage());
            expect(
                    helper,
                    said.contains("late") && said.contains("EconomyTest") && said.contains("Economy.load(...)"),
                    "the refusal does not name the entry, its class and the fix: %s",
                    said);
            expect(helper, Economy.entries().size() == before, "a refused price is in the registry");
            helper.succeed();
            return;
        }
        throw failure(helper, "a price was registered after start-up");
    }

    /** What a listener to the account is told of each payment of one charter. */
    private static final class Heard {
        private final MinecraftServer server;
        private final CharterId charter;
        private final List<AccountChange> changes = new ArrayList<>();

        Heard(GameTestHelper helper) {
            this.server = helper.getLevel().getServer();
            this.charter = CharterId.random();
            String name = "Payments " + charter.value().toString().substring(0, 8);
            expect(
                    helper,
                    Charters.found(server, UUID.randomUUID(), name, charter).isEmpty(),
                    "founding a charter was refused");
            CharterEvents.ACCOUNT_CHANGED.register((from, changed, change) -> {
                if (changed.id().equals(charter)) {
                    changes.add(change);
                }
            });
        }

        String name() {
            return Charters.findOrThrow(server, charter).orElseThrow().name();
        }

        /** The one change since the last call, which has to add up. */
        AccountChange next(GameTestHelper helper, String what) {
            expect(helper, changes.size() == 1, "%s was heard as %s", what, changes);
            AccountChange change = changes.removeFirst();
            long dollars = switch (change.payment()) {
                case Income income -> change.account() - change.debt();
                case Price price -> change.debt() - change.account();
            };
            long parts = change.payment().parts().stream()
                    .mapToLong(Payment.Part::dollars)
                    .sum();
            expect(
                    helper,
                    dollars == change.payment().dollars() && parts == dollars,
                    "%s does not add up: %s",
                    what,
                    change);
            return change;
        }

        /** As {@link #next}, for a payment of {@code entry} alone at its own dollars. */
        void one(GameTestHelper helper, EconomyEntry entry, String verb) {
            AccountChange change = next(helper, verb + " of " + entry);
            expect(
                    helper,
                    change.payment().parts().equals(List.of(new Payment.Part(entry, 1, entry.dollars()))),
                    "%s of %s is told as %s",
                    verb,
                    entry,
                    change);
        }
    }

    @GameTest
    public void everyPaymentNamesItsEntryAndAddsUp(GameTestHelper helper) {
        Heard heard = new Heard(helper);
        MinecraftServer server = heard.server;
        CharterId charter = heard.charter;
        for (EconomyEntry entry : Economy.entries()) {
            switch (entry) {
                case Gain gain -> {
                    Income income = switch (gain) {
                        case Gain.Payout payout -> payout.income();
                        case Gain.Ware ware -> ware.income(1);
                    };
                    Charters.deposit(server, charter, income);
                    heard.one(helper, entry, "a deposit");
                    // In debt first, so that a sale is split.
                    TestMoney.borrow(server, charter, 3);
                    heard.next(helper, "a loan");
                    Charters.sell(server, charter, income);
                    heard.one(helper, entry, "a sale");
                }
                case Cost cost -> {
                    Price price = switch (cost) {
                        case Cost.Charge charge -> charge.price();
                        case Cost.Rate rate -> rate.price(1);
                    };
                    TestMoney.deposit(server, charter, entry.dollars());
                    heard.next(helper, "a deposit");
                    Charters.spend(server, charter, price);
                    heard.one(helper, entry, "a spend");
                    Charters.spendOnDebt(server, charter, price);
                    heard.one(helper, entry, "a spend on debt");
                    Charters.borrow(server, charter, price);
                    heard.one(helper, entry, "a loan");
                }
            }
        }
        helper.succeed();
    }

    /** A mixed hold at an outpost and part of a unit: the parts keep what each is for, and still add up. */
    @GameTest
    public void aMixedSaleAndPartOfAUnitKeepTheirParts(GameTestHelper helper) {
        Gain.Ware iron = OreType.IRONIUM.sale();
        Gain.Ware gold = OreType.GOLDIUM.sale();
        Income hold = Income.sum(List.of(iron.income(3, 80), gold.income(2, 80), iron.income(4, 80)));
        long ironEach = iron.dollars() * 80 / 100;
        long goldEach = gold.dollars() * 80 / 100;
        expect(
                helper,
                hold.parts()
                                .equals(List.of(
                                        new Payment.Part(iron, 7, 7 * ironEach),
                                        new Payment.Part(gold, 2, 2 * goldEach)))
                        && hold.dollars() == 7 * ironEach + 2 * goldEach,
                "a mixed hold is told as %s",
                hold);
        Price quarter = FuelPrices.COOLANT_CANISTER.priceOfParts(1, 4);
        long rounded = Math.ceilDiv(FuelPrices.COOLANT_CANISTER.dollars(), 4);
        expect(
                helper,
                quarter.parts().equals(List.of(new Payment.Part(FuelPrices.COOLANT_CANISTER, 0.25, rounded))),
                "a quarter of a canister is told as %s",
                quarter);
        helper.succeed();
    }

    @GameTest
    public void theOperatorsMoneyNamesAnEntryOfItsOwn(GameTestHelper helper) {
        Heard heard = new Heard(helper);
        for (String verb : List.of("deposit", "spend")) {
            heard.server
                    .getCommands()
                    .performPrefixedCommand(
                            heard.server.createCommandSourceStack(),
                            "deepcharter charter account " + verb + " \"" + heard.name() + "\" 7");
            List<Payment.Part> parts = heard.next(helper, verb).payment().parts();
            expect(
                    helper,
                    parts.size() == 1
                            && parts.getFirst().dollars() == 7
                            && parts.getFirst().entry().id().getPath().equals("operator/" + verb)
                            && !Economy.entries().contains(parts.getFirst().entry()),
                    "the operator's %s is told as %s",
                    verb,
                    parts);
        }
        helper.succeed();
    }
}
