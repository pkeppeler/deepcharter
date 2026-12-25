package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.economy.Gain;
import io.github.pkeppeler.deepcharter.economy.Income;
import io.github.pkeppeler.deepcharter.economy.Price;
import io.github.pkeppeler.deepcharter.economy.Refund;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.MethodModel;
import java.lang.classfile.PseudoInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Every place in the game's code where money is made or moved, read from the mod's class files, so no way of writing a
 * call hides it. One line a method: what makes or moves the money, how many times, and the entries the method names.
 */
public final class MoneyMoves {
    private static final Set<ClassDesc> MONEY = Set.of(desc(Income.class), desc(Price.class), desc(Refund.class));
    private static final Set<ClassDesc> ENTRIES = Set.of(
            desc(EconomyEntry.class),
            desc(Gain.class),
            desc(Gain.Payout.class),
            desc(Gain.Ware.class),
            desc(Cost.class),
            desc(Cost.Charge.class),
            desc(Cost.Rate.class),
            desc(Cost.ByDepth.class));
    /** What a record that holds a price has of its own. */
    private static final Set<String> OF_A_RECORD = Set.of("equals", "hashCode", "toString");

    /** The ways money moves an account, from the outside in: none is left to be called with no line. */
    private static final Map<ClassDesc, Set<String>> VERBS = Map.of(
            desc(Charters.class), Set.of("deposit", "sell", "spend", "spendOnDebt", "borrow", "refund"),
            desc(CharterData.class), Set.of("deposit", "sell", "spend", "spendOnDebt", "borrow", "refund"),
            desc(Charter.class), Set.of("withAccount", "withDebt", "<init>"));
    /** What makes money by its nature: only its callers are of interest. */
    private static final Set<String> MAKERS = Set.of(
            Income.class.getName(),
            Price.class.getName(),
            Refund.class.getName(),
            Gain.Payout.class.getName(),
            Gain.Ware.class.getName(),
            Cost.Charge.class.getName(),
            Cost.Rate.class.getName(),
            Cost.ByDepth.class.getName());

    private MoneyMoves() {}

    /** Every class of the mod, the client's too, as its class file has it. */
    public static List<ClassModel> classes() {
        List<ClassModel> classes = new ArrayList<>();
        for (Path root : FabricLoader.getInstance()
                .getModContainer(DeepCharter.MOD_ID)
                .orElseThrow()
                .getRootPaths()) {
            try (Stream<Path> files = Files.walk(root)) {
                for (Path file :
                        files.filter(path -> path.toString().endsWith(".class")).toList()) {
                    classes.add(ClassFile.of().parse(Files.readAllBytes(file)));
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return classes;
    }

    /** The name a class goes by in Java, {@code $} and all. */
    public static String name(ClassModel model) {
        return model.thisClass().asInternalName().replace('/', '.');
    }

    /** A line for each method of {@code classes} that makes or moves money, sorted. */
    public static List<String> lines(List<ClassModel> classes) {
        Set<String> lines = new TreeSet<>();
        for (ClassModel model : classes) {
            if (MAKERS.contains(name(model))) {
                continue;
            }
            // A lambda counts as part of the method it is written in.
            Map<String, Found> methods = new TreeMap<>();
            for (MethodModel method : model.methods()) {
                String name = method.methodName().stringValue();
                if (OF_A_RECORD.contains(name)) {
                    continue;
                }
                String owner = name.startsWith("lambda$") ? name.substring(7, name.lastIndexOf('$')) : name;
                read(method, methods.computeIfAbsent(owner, ignored -> new Found()));
            }
            methods.forEach((method, found) -> {
                if (!found.moves.isEmpty()) {
                    lines.add(shortName(name(model)) + "." + method + ": " + found);
                }
            });
        }
        return List.copyOf(lines);
    }

    /** The lines of {@code now} that are not in {@code listed}, and those that are gone, each with its sign. */
    public static List<String> changes(List<String> listed, List<String> now) {
        List<String> changes = new ArrayList<>();
        Set<String> known = new HashSet<>(listed);
        Set<String> found = new HashSet<>(now);
        now.stream().filter(line -> !known.contains(line)).forEach(line -> changes.add("+ " + line));
        listed.stream().filter(line -> !found.contains(line)).forEach(line -> changes.add("- " + line));
        return changes;
    }

    /** What one method does with money. */
    private static final class Found {
        private final Map<String, Integer> moves = new TreeMap<>();
        private final Set<String> entries = new TreeSet<>();

        @Override
        public String toString() {
            String what = moves.entrySet().stream()
                    .map(move -> move.getKey() + (move.getValue() > 1 ? " x" + move.getValue() : ""))
                    .collect(Collectors.joining(", "));
            return what + (entries.isEmpty() ? "" : " of " + String.join(", ", entries));
        }
    }

    private static void read(MethodModel method, Found found) {
        // The numbers written out right before a call are its last arguments: a raised one is another line.
        List<String> numbers = new ArrayList<>();
        method.code()
                .ifPresent(code -> code.forEach(element -> {
                    if (element instanceof PseudoInstruction) {
                        return;
                    }
                    if (element instanceof ConstantInstruction constant
                            && constant.constantValue() instanceof Number number) {
                        numbers.add(number.toString());
                        return;
                    }
                    List<String> written = List.copyOf(numbers);
                    numbers.clear();
                    read(element, written, found);
                }));
    }

    private static void read(CodeElement element, List<String> written, Found found) {
        switch (element) {
            case InvokeInstruction invoke -> {
                MethodTypeDesc type = invoke.typeSymbol();
                List<String> last =
                        written.subList(Math.max(0, written.size() - type.parameterCount()), written.size());
                String numbers = last.isEmpty() ? "" : "(" + String.join(", ", last) + ")";
                call(invoke.owner().asSymbol(), invoke.name().stringValue(), numbers, type.returnType(), found);
            }
            case InvokeDynamicInstruction dynamic ->
                dynamic.bootstrapArgs().forEach(arg -> {
                    // A lambda's own body is a method of the class, read there.
                    if (arg instanceof DirectMethodHandleDesc target
                            && !target.methodName().startsWith("lambda$")) {
                        call(
                                target.owner(),
                                target.methodName(),
                                "",
                                target.invocationType().returnType(),
                                found);
                    }
                });
            case FieldInstruction field
            when ENTRIES.contains(field.typeSymbol()) ->
                found.entries.add(
                        shortName(field.owner().asSymbol()) + "." + field.name().stringValue());
            case TypeCheckInstruction cast
            when ENTRIES.contains(cast.type().asSymbol()) ->
                found.entries.add(
                        "a cast to " + cast.type().asSymbol().displayName().replace('$', '.'));
            default -> {
                // Nothing else makes money or names an entry.
            }
        }
    }

    private static void call(ClassDesc owner, String name, String written, ClassDesc returns, Found found) {
        if (MONEY.contains(returns) || VERBS.getOrDefault(owner, Set.of()).contains(name)) {
            found.moves.merge(owner.displayName().replace('$', '.') + "." + name + written, 1, Integer::sum);
        } else if (ENTRIES.contains(returns)) {
            found.entries.add(shortName(owner) + "." + name);
        }
    }

    private static ClassDesc desc(Class<?> type) {
        return type.describeConstable().orElseThrow();
    }

    private static String shortName(ClassDesc type) {
        return shortName(type.packageName() + "." + type.displayName());
    }

    private static String shortName(String name) {
        return name.replace("io.github.pkeppeler.deepcharter.", "").replace('$', '.');
    }
}
