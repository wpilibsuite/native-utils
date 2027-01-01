package org.wpilib.nativeutils.java;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;

/** Generates the UTF-8 list consumed by org.wpilib.util.runtime.ClassPreloader. */
@CacheableTask
public abstract class PreloadListGenerationTask extends DefaultTask {
  /** The robot JAR or class directories. Every application class is a root. */
  @Classpath
  public abstract ConfigurableFileCollection getApplicationClasses();

  /** Runtime libraries searched for references from application classes. */
  @Classpath
  public abstract ConfigurableFileCollection getClassPath();

  /** Also preload unreferenced library classes. */
  @Input
  public abstract Property<Boolean> getIncludeAll();

  @OutputFile
  public abstract RegularFileProperty getPreloadListFile();

  @Input
  public abstract Property<Integer> getJavaVersion();

  @Input
  public abstract SetProperty<String> getExcludePrefixes();

  @Input
  public abstract SetProperty<String> getIncludePrefixes();

  @Input
  public abstract SetProperty<String> getExcludeClasses();

  @Input
  public abstract SetProperty<String> getIncludeClasses();

  public PreloadListGenerationTask() {
    getIncludeAll().convention(false);
    getJavaVersion().convention(Runtime.version().feature());
  }

  private static Set<String> names(SetProperty<String> input) {
    return input.get().stream().map(s -> s.replace('/', '.')).collect(Collectors.toSet());
  }

  @TaskAction
  public void generate() throws IOException {
    var excludeClasses = names(getExcludeClasses());
    var includeClasses = names(getIncludeClasses());
    var excludePrefixes = names(getExcludePrefixes());
    var includePrefixes = names(getIncludePrefixes());
    Predicate<String> include = name -> includeClasses.contains(name)
        || includePrefixes.stream().anyMatch(name::startsWith);
    Predicate<String> exclude = name -> {
      if (includeClasses.contains(name)) {
        return false;
      }
      return excludeClasses.contains(name)
          || (excludePrefixes.stream().anyMatch(name::startsWith) && !include.test(name));
    };

    try (var scanner = new PreloadScanner(getJavaVersion().get())) {
      // GradleRIO places dependency JARs ahead of the application JAR on the robot.
      scanner.addClassPath(getClassPath(), false);
      scanner.addClassPath(getApplicationClasses(), true);
      var classes = scanner.scan(getIncludeAll().get(), include, exclude);
      Files.writeString(getPreloadListFile().get().getAsFile().toPath(),
          String.join("\n", classes) + (classes.isEmpty() ? "" : "\n"));
    }
  }
}
