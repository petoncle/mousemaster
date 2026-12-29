package mousemaster.qt;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.InterfaceMethodRefEntry;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.classfile.constantpool.MethodRefEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QtClassesTest {

    /** A call to a class that the Qt library lacks throws an UnsatisfiedLinkError. */
    @Test
    void theQtLibraryHasEachClassThatWeCall() throws IOException, ClassNotFoundException {
        List<String> libraryClasses = Files.readAllLines(Path.of("src/main/qt/classes.txt"));
        Set<String> missingClasses = new TreeSet<>();
        for (String name : calledClasses()) {
            Class<?> calledClass = Class.forName(name, false, getClass().getClassLoader());
            String libraryClass = name.replace("io.qt.core.", "QtJambiCore/")
                                      .replace("io.qt.gui.", "QtJambiGui/")
                                      .replace('$', '_');
            boolean isNative = Arrays.stream(calledClass.getDeclaredMethods())
                                     .map(Method::getModifiers)
                                     .anyMatch(Modifier::isNative);
            if (isNative && !libraryClasses.contains(libraryClass))
                missingClasses.add(libraryClass);
        }
        // QtJambi always has its lists.
        missingClasses.remove("QtJambiCore/QList");
        assertEquals(Set.of(), missingClasses);
    }

    private static Set<String> calledClasses() throws IOException {
        Set<String> calledClasses = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("target/classes/mousemaster"))) {
            for (Path file : files.filter(file -> file.toString().endsWith(".class")).toList()) {
                for (PoolEntry entry : ClassFile.of().parse(file).constantPool()) {
                    if (!(entry instanceof MethodRefEntry || entry instanceof InterfaceMethodRefEntry))
                        continue;
                    String name = ((MemberRefEntry) entry).owner().asInternalName().replace('/', '.');
                    if (name.startsWith("io.qt.core.") || name.startsWith("io.qt.gui."))
                        calledClasses.add(name);
                }
            }
        }
        return calledClasses;
    }

}
