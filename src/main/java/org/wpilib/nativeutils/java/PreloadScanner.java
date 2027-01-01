package org.wpilib.nativeutils.java;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.jar.JarFile;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

/** Scans deployed bytecode without loading robot code or searching Gradle's own class path. */
final class PreloadScanner implements Closeable {
  private interface ClassSource {
    InputStream open() throws IOException;
  }

  private final Map<String, ClassSource> sources = new HashMap<>();
  private final List<JarFile> jars = new ArrayList<>();
  private final Set<String> roots = new HashSet<>();
  private final Runtime.Version version;

  PreloadScanner(int javaVersion) {
    version = Runtime.Version.parse(Integer.toString(javaVersion));
  }

  void addClassPath(Iterable<File> classPath, boolean application) throws IOException {
    for (File file : classPath) {
      if (file.isDirectory()) {
        var root = file.toPath();
        try (var paths = Files.walk(root)) {
          paths.filter(Files::isRegularFile).forEach(path -> addEntry(
              root.relativize(path).toString().replace(File.separatorChar, '/'),
              () -> Files.newInputStream(path), application));
        }
      } else if (file.isFile()) {
        // Use the target JVM's view of multi-release JARs, including version-only classes.
        JarFile jar;
        try {
          jar = new JarFile(file, false, ZipFile.OPEN_READ, version);
        } catch (ZipException e) {
          // The runtime classpath can contain plain files. Still report broken JARs and ZIPs.
          String name = file.getName().toLowerCase(Locale.ROOT);
          if (name.endsWith(".jar") || name.endsWith(".zip")) {
            throw e;
          }
          continue;
        }
        jars.add(jar);
        jar.versionedStream().forEach(entry ->
            addEntry(entry.getName(), () -> jar.getInputStream(entry), application));
      }
    }
  }

  private void addEntry(String path, ClassSource source, boolean application) {
    if (!path.endsWith(".class") || path.startsWith("META-INF/")) {
      return;
    }
    String name = path.substring(0, path.length() - ".class".length());
    String simpleName = name.substring(name.lastIndexOf('/') + 1);
    if (simpleName.equals("module-info") || simpleName.equals("package-info") || simpleName.isEmpty()) {
      return;
    }
    String binaryName = name.replace('/', '.');
    sources.putIfAbsent(binaryName, source);
    if (application) {
      roots.add(binaryName);
    }
  }

  Set<String> scan(boolean includeAll, Predicate<String> include, Predicate<String> exclude) throws IOException {
    sources.keySet().removeIf(exclude);
    if (includeAll) {
      return new TreeSet<>(sources.keySet());
    }

    Set<String> results = new TreeSet<>();
    for (String name : sources.keySet()) {
      if (roots.contains(name) || include.test(name)) {
        results.add(name);
      }
    }
    var pending = new ArrayDeque<>(results);

    // ASM's remapper visits types in declarations, annotations, instructions, and bootstrap
    // arguments (including constructor and method references). Preserve the names unchanged.
    var references = new Remapper() {
      @Override
      public String map(String internalName) {
        String name = internalName.replace('/', '.');
        if (sources.containsKey(name) && results.add(name)) {
          pending.add(name);
        }
        return internalName;
      }
    };
    while (!pending.isEmpty()) {
      String name = pending.remove();
      try (var stream = sources.get(name).open()) {
        new ClassReader(stream).accept(new ClassRemapper(new ClassWriter(0), references),
            ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
      } catch (IllegalArgumentException e) {
        throw new IOException("Could not scan class " + name, e);
      }
    }
    return results;
  }

  @Override
  public void close() throws IOException {
    IOException failure = null;
    for (var jar : jars) {
      try {
        jar.close();
      } catch (IOException e) {
        if (failure == null) {
          failure = e;
        } else {
          failure.addSuppressed(e);
        }
      }
    }
    if (failure != null) {
      throw failure;
    }
  }
}
