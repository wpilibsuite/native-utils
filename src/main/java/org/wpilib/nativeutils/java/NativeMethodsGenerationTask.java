package org.wpilib.nativeutils.java;

import java.io.IOException;
import java.nio.file.Files;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/** Generates a C++ JNINativeMethod table for one compiled Java class. */
@CacheableTask
public abstract class NativeMethodsGenerationTask extends DefaultTask {
  @InputFile
  @PathSensitive(PathSensitivity.NONE)
  public abstract RegularFileProperty getInputFile();

  @OutputFile
  public abstract RegularFileProperty getOutputFile();

  @TaskAction
  public void generate() throws IOException {
    var lines = new NativeMethodsGenerator().generate(getInputFile().get().getAsFile().toPath());
    Files.writeString(getOutputFile().get().getAsFile().toPath(), String.join("\n", lines) + "\n");
  }
}
