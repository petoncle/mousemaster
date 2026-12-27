package mousemaster;

import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;

import java.net.URL;
import java.util.function.BooleanSupplier;

/** Leaves out of the native image the code that only a run on the JVM needs. */
final class NativeImageSubstitutions {

    static final class QtJambiPresent implements BooleanSupplier {

        @Override
        public boolean getAsBoolean() {
            try {
                Class.forName("io.qt.internal.LibraryBundle", false,
                        QtJambiPresent.class.getClassLoader());
                return true;
            } catch (ClassNotFoundException e) {
                return false;
            }
        }

    }

}

/** Reads with an XML parser the libraries that a jar or a directory of the class path lists. */
@TargetClass(className = "io.qt.internal.LibraryBundle",
        onlyWith = NativeImageSubstitutions.QtJambiPresent.class)
final class Target_io_qt_internal_LibraryBundle {

    @Substitute
    public static Target_io_qt_internal_LibraryBundle read(URL url) {
        return null;
    }

}

/** Checks the signatures of a jar. */
@TargetClass(className = "java.util.jar.JarFile")
final class Target_java_util_jar_JarFile {

    @Substitute
    private void maybeInstantiateVerifier() {
    }

    @Substitute
    private void initializeVerifier() {
    }

}

/** Builds a class for the annotations of a module. */
@TargetClass(className = "java.lang.Module")
final class Target_java_lang_Module {

    @Substitute
    private Class<?> loadModuleInfoClass() {
        return Object.class;
    }

}
