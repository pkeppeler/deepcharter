package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.Gain;
import io.github.pkeppeler.deepcharter.economy.Income;
import io.github.pkeppeler.deepcharter.economy.Price;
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
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.gametest.framework.GameTestHelper;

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
}
