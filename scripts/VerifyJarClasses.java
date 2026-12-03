import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Links every com.fileapex class found in the jars of a directory with the JVM bytecode verifier switched on.
 * ProGuard rewrites stack maps and a bad rewrite only shows up when the class loads on a user's machine.
 * Usage: java -Xverify:all VerifyJarClasses.java <dir with the processed jars>
 */
public class VerifyJarClasses {
    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        File[] jars = dir.listFiles((d, name) -> name.endsWith(".jar"));
        if (jars == null || jars.length == 0) {
            System.err.println("No jars in " + dir);
            System.exit(2);
        }
        List<URL> urls = new ArrayList<>();
        for (File jar : jars) urls.add(jar.toURI().toURL());
        int checked = 0;
        List<String> broken = new ArrayList<>();
        try (URLClassLoader loader = new URLClassLoader(urls.toArray(new URL[0]), null)) {
            for (File jar : jars) {
                try (JarFile file = new JarFile(jar)) {
                    Enumeration<JarEntry> entries = file.entries();
                    while (entries.hasMoreElements()) {
                        String name = entries.nextElement().getName();
                        if (!name.startsWith("com/fileapex/") || !name.endsWith(".class")) continue;
                        String className = name.substring(0, name.length() - ".class".length()).replace('/', '.');
                        try {
                            Class.forName(className, false, loader).getDeclaredMethods();
                            checked++;
                        } catch (VerifyError | ClassFormatError error) {
                            broken.add(className + ": " + firstLine(error));
                        } catch (LinkageError ignoredMissingDependency) {
                            // A desktop class that needs a library outside these jars is not a bytecode fault.
                        }
                    }
                }
            }
        }
        if (!broken.isEmpty()) {
            System.err.println(broken.size() + " class(es) fail bytecode verification:");
            broken.forEach(line -> System.err.println("  " + line));
            System.exit(1);
        }
        System.out.println("Verified " + checked + " FileApex classes");
    }

    private static String firstLine(Throwable error) {
        String message = String.valueOf(error);
        int end = message.indexOf('\n');
        return end < 0 ? message : message.substring(0, end);
    }
}
