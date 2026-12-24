import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.constantpool.LoadableConstantEntry;
import java.lang.classfile.constantpool.MethodHandleEntry;
import java.lang.classfile.constantpool.MethodTypeEntry;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LineNumber;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Pod door gate (#2350, ADR 0231): fails when the mod makes a pod, or takes one out of the world, anywhere but in {@code Pods}, whose
 * calls take the reason that the play log writes.
 *
 * <p>It reads compiled classes, so a receiver's type is what javac resolved. Outside {@code Pods} it fails on:
 * <ul>
 * <li>{@code discard}, {@code kill}, {@code remove} or {@code setRemoved} on a {@code PodEntity}, called or referenced;
 * <li>{@code EntityType.create} or {@code spawn} whose result is cast to {@code PodEntity}, or in a method that reads or asks for a pod
 * type of {@code PodRegistry};
 * <li>{@code new PodEntity}, but for the factory in {@code PodRegistry}.
 * </ul>
 *
 * <p>Known limits: a pod held as an {@code Entity} is not seen being removed (the play log still writes it as destroyed), a type passed
 * in from another method and created without a cast is not seen being made, and neither is one made from a command ({@code /summon}), from
 * NBT, or added with a bare {@code addFreshEntity}.
 *
 * <p>A deliberate exception ends its line, or has in the comment lines just above it, {@code // pod-door: <reason>}.
 *
 * <p>Usage: java PodDoorGate.java --classes dir... --sources dir...
 */
public final class PodDoorGate {
    private static final String BASE = "io/github/pkeppeler/deepcharter/pod/";
    private static final String POD = BASE + "PodEntity";
    private static final String DOOR = BASE + "Pods";
    private static final String REGISTRY = BASE + "PodRegistry";
    private static final String ENTITY_TYPE = "net/minecraft/world/entity/EntityType";
    private static final Set<String> REMOVALS = Set.of("discard", "kill", "remove", "setRemoved");
    private static final Set<String> MAKERS = Set.of("create", "spawn");
    private static final Pattern MARKER = Pattern.compile("//\\s*pod-door:\\s*\\S");

    public static void main(String[] args) throws IOException {
        List<Path> classes = new ArrayList<>();
        List<Path> sources = new ArrayList<>();
        List<Path> into = null;
        for (String arg : args) {
            if (arg.equals("--classes")) {
                into = classes;
            } else if (arg.equals("--sources")) {
                into = sources;
            } else if (into != null) {
                into.add(Path.of(arg));
            } else {
                throw new IllegalArgumentException("unknown argument " + arg);
            }
        }
        Set<String> found = new TreeSet<>();
        for (Path root : classes) {
            if (!Files.isDirectory(root)) {
                continue;
            }
            try (Stream<Path> files = Files.walk(root)) {
                for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                    check(ClassFile.of().parse(Files.readAllBytes(file)), sources, found);
                }
            }
        }
        if (!found.isEmpty()) {
            found.forEach(System.out::println);
            System.out.println("A pod is made and removed only through Pods (pod/Pods.java), which takes a PodReason and writes the play log:"
                    + " use Pods.spawn or Pods.remove, or PodTug.retire for a tug. A deliberate exception ends with '// pod-door: <reason>'.");
            System.exit(1);
        }
    }

    private static void check(ClassModel model, List<Path> sources, Set<String> found) throws IOException {
        String name = model.thisClass().asInternalName();
        if (name.equals(DOOR) || name.startsWith(DOOR + "$")) {
            return;
        }
        for (MethodModel method : model.methods()) {
            CodeModel code = method.code().orElse(null);
            if (code != null) {
                check(model, code.elementList(), sources, found);
            }
        }
    }

    private static void check(ClassModel model, List<CodeElement> code, List<Path> sources, Set<String> found) throws IOException {
        String name = model.thisClass().asInternalName();
        boolean readsPodType = code.stream()
                .anyMatch(element -> element instanceof FieldInstruction field
                                && field.owner().asInternalName().equals(REGISTRY)
                                && field.type().stringValue().equals("L" + ENTITY_TYPE + ";")
                        || element instanceof InvokeInstruction lookup
                                && lookup.owner().asInternalName().equals(REGISTRY)
                                && lookup.type().stringValue().endsWith(")L" + ENTITY_TYPE + ";"));
        int line = 0;
        for (int i = 0; i < code.size(); i++) {
            CodeElement element = code.get(i);
            String what = null;
            if (element instanceof LineNumber number) {
                line = number.line();
            } else if (element instanceof InvokeInstruction call) {
                String owner = call.owner().asInternalName();
                String called = call.name().stringValue();
                if (owner.equals(POD) && REMOVALS.contains(called)) {
                    what = "removes a pod (" + called + ")";
                } else if (owner.equals(POD) && called.equals("<init>") && !name.equals(POD)) {
                    what = "makes a pod (new PodEntity)";
                } else if (owner.equals(ENTITY_TYPE) && MAKERS.contains(called) && (readsPodType || castToPod(code, i + 1))) {
                    what = "makes a pod (EntityType." + called + ")";
                }
            } else if (element instanceof InvokeDynamicInstruction dynamic) {
                for (LoadableConstantEntry argument : dynamic.invokedynamic().bootstrap().arguments()) {
                    if (argument instanceof MethodHandleEntry handle) {
                        String owner = handle.reference().owner().asInternalName();
                        String called = handle.reference().name().stringValue();
                        // javac names the declaring class in a handle, so the receiver's type is read off the call site.
                        if (REMOVALS.contains(called) && (owner.equals(POD) || takesPod(dynamic))) {
                            what = "removes a pod (" + called + ")";
                        } else if (owner.equals(POD) && called.equals("<init>") && !name.equals(REGISTRY)) {
                            what = "makes a pod (PodEntity::new)";
                        }
                    }
                }
            }
            if (what != null) {
                report(model, line, what, sources, found);
            }
        }
    }

    /** Whether a method reference is bound to a pod, or takes one as its receiver. */
    private static boolean takesPod(InvokeDynamicInstruction dynamic) {
        String pod = "L" + POD + ";";
        return dynamic.typeSymbol().parameterList().stream().anyMatch(type -> type.descriptorString().equals(pod))
                || dynamic.invokedynamic().bootstrap().arguments().stream()
                        .anyMatch(argument -> argument instanceof MethodTypeEntry type
                                && type.descriptor().stringValue().startsWith("(" + pod));
    }

    private static boolean castToPod(List<CodeElement> code, int from) {
        for (int i = from; i < code.size(); i++) {
            if (code.get(i) instanceof java.lang.classfile.Instruction next) {
                return next instanceof TypeCheckInstruction cast && cast.type().asInternalName().equals(POD);
            }
        }
        return false;
    }

    private static void report(ClassModel model, int line, String what, List<Path> sources, Set<String> found) throws IOException {
        String name = model.thisClass().asInternalName();
        String file = model.findAttribute(Attributes.sourceFile())
                .map(attribute -> attribute.sourceFile().stringValue())
                .orElse(name.substring(name.lastIndexOf('/') + 1) + ".java");
        String relative = name.substring(0, name.lastIndexOf('/') + 1) + file;
        for (Path root : sources) {
            Path source = root.resolve(relative);
            if (Files.isRegularFile(source) && marked(Files.readAllLines(source), line - 1)) {
                return;
            }
        }
        found.add(relative + ":" + line + " " + what + " outside the pod door");
    }

    private static boolean marked(List<String> lines, int at) {
        if (at < 0 || at >= lines.size()) {
            return false;
        }
        if (MARKER.matcher(lines.get(at)).find()) {
            return true;
        }
        for (int i = at - 1; i >= 0 && lines.get(i).strip().startsWith("//"); i--) {
            if (MARKER.matcher(lines.get(i)).find()) {
                return true;
            }
        }
        return false;
    }
}
