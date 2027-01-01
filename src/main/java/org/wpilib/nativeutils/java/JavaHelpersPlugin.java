package org.wpilib.nativeutils.java;

import org.gradle.api.JavaVersion;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.tasks.bundling.Jar;
import org.gradle.api.tasks.compile.JavaCompile;

/** Java tasks shared by NativeUtils and GradleRIO without requiring native toolchains. */
public class JavaHelpersPlugin implements Plugin<Project> {
  public static final String PRELOAD_TASK = "generatePreloadList";

  @Override
  public void apply(Project project) {
    project.getPlugins().withType(JavaPlugin.class, plugin -> {
      var jar = project.getTasks().named(JavaPlugin.JAR_TASK_NAME, Jar.class);
      var runtime = project.getConfigurations().named(JavaPlugin.RUNTIME_CLASSPATH_CONFIGURATION_NAME);
      var compileJava = project.getTasks().named(JavaPlugin.COMPILE_JAVA_TASK_NAME, JavaCompile.class);
      var targetVersion = compileJava.map(compile -> {
        var release = compile.getOptions().getRelease().getOrNull();
        return release != null ? release
            : Integer.parseInt(JavaVersion.toVersion(compile.getTargetCompatibility()).getMajorVersion());
      });
      project.getTasks().register(PRELOAD_TASK, PreloadListGenerationTask.class, task -> {
        task.setGroup("NativeUtils");
        task.setDescription("Lists application classes and their reachable runtime dependencies.");
        task.getApplicationClasses().from(jar.flatMap(Jar::getArchiveFile));
        task.getClassPath().from(runtime);
        task.getJavaVersion().convention(targetVersion);
        task.getPreloadListFile().convention(project.getLayout().getBuildDirectory().file("preload/classes.txt"));
      });
    });
  }
}
