# Native Utils and Toolchain Plugin

![CI](https://github.com/wpilibsuite/native-utils/workflows/CI/badge.svg)

## DSL Documentation for Native Utils

```
nativeUtils {
  // Linux desktop builds use gcc-14/g++-14 by default to match the WPILib
  // package build environment. Set false to use Gradle's normal toolchain
  // selection instead.
  requireVersionedLinuxGcc = true
  // Or keep the override enabled and point it at another compatible GCC pair.
  linuxCCompilerExecutable = "gcc-14"
  linuxCppCompilerExecutable = "g++-14"

  platformConfigs {
    linuxathena {
      // The platform path for archives. Must be set
      platformPath = "linux/athena"

      cppCompiler {
        // Args for debug and release
        args << ""
        // Args for debug
        debugArgs << ""
        // Args for release
        releaseArgs << ""
      }
      // These are identical to cppCompiler
      linker {}
      cCompiler {}
      assembler {}
      objcppCompiler {}
      objcCompiler {}
    }
  }

  // Windows specific functionality to export all symbols from a binary automatically
  exportsConfigs {
    libName {
      x86ExcludeSymbols << ""
      x64ExcludeSymbols << ""
      excludeBuildTypes << ""
      x86SymbolFilter = { symbols ->
        symbols.removeIf({ !it.startsWith('HAL_') && !it.startsWith('HALSIM_') })
      }
      x64SymbolFilter = { symbols ->
        symbols.removeIf({ !it.startsWith('HAL_') && !it.startsWith('HALSIM_') })
      }
    }
  }
  // Multi platform way to expose only a limited number of symbols
  // Used to do private symbols. Can not cross libraries with exportsConfigs
  privateExportsConfigs {
    libName {
      exportsFile = project.file("path/to/symbols/files")
    }

  }
  // Add a dependency
  dependencyConfigs {
    libraryName {
      groupId = ""
      artifactId = ""
      headerClassifier = ""
      sourceClassifier = ""
      ext = ""
      version = ""
      // If the shared dependencies are used at runtime, or just linking
      // Defaults to true
      sharedUsedAtRuntime = true
      sharedPlatforms << ""
      staticPlatforms << ""
    }
  }
  // Add a dependency using files that are already on disk. The map keys are
  // native platform names, and the values are paths to link/runtime files.
  // Platforms omitted from either map use this dependency as header-only.
  nativeDependencyContainer {
    create("localLibrary", org.wpilib.nativeutils.dependencies.WPIOnDiskDependency) {
      headers = project.layout.projectDirectory.dir("path/to/include")
      buildDependencies.put("linuxx64", ["path/to/liblocal.a"])
      runtimeDependencies.put("linuxx64", ["path/to/liblocal.so"])
    }
  }
  // Add
  combinedDependencyConfigs {
    combinedName {
      // The name to use from use*Library
      libraryName = ""
      // The platforms to apply to
      targetPlatforms << ""
      // The dependencies to combine
      dependencies << ""
    }
  }
}

// Get the platform path for a binary
nativeUtils.getPlatformPath(NativeBinarySpec binary)
// Get the classifier for a dependency
nativeUtils.getDependencyClassifier(NativeBinarySpec, boolean isStaticDependnecy)
// Get the classifier for a published binary
nativeUtils.getPublishClassifier(NativeLibraryBinarySpec)

// Add libraries that are required to build, add to all binaries for a component
nativeUtils.useRequiredLibrary(ComponentSpec, String... libraries)
// Add libraries that are required to build, add to specific binary
nativeUtils.useRequiredLibrary(BinarySpec, String.. libraries)

// Add libraries that are optional, add to all binaries for a component
nativeUtils.useOptionalLibrary(ComponentSpec, String... libraries)
// Add libraries that are optional, add to specific binary
nativeUtils.useOptionalLibrary(BinarySpec, String.. libraries)
// The optional ones will be silently skipped

// Add all native utils platforms to a component
nativeUtils.useAllPlatforms(ComponentSpec)

// Update a platform (see platformsConfig block above for documentation)
// This can be used for adding or removing args.
nativeUtils.configurePlatform("platformName") {
}

// Add all arguments for a platform to the binary
nativeUtils.usePlatformArguments(NativeBinarySpec)

// Add all arguments for a platform to all components of a binary
nativeUtils.usePlatformArguments(NativeComponentSpec)

// Add WPI extensions to Native Utils
// See below for DSL of these extensions
nativeUtils.addWpiNativeUtils()

// This adds all the WPILib dependencies, along with combined deps for
// wpilib and driver. They still need to manually be added to individual
// components. These just add to the back end
nativeUtils.wpi.configureDependencies {
  // These are the 3 separate versions used for wpi
  // deps. They should be kept in sync.
  wpiVersion = ""
  mrcLibVersion = ""
  opencvVersion = ""
}

// The 8 below get the string representation of the main platforms
// For use comparing to binary.targetPlatform.name
nativeUtils.wpi.platforms.linuxarm64
nativeUtils.wpi.platforms.systemcore
nativeUtils.wpi.platforms.windowsx64
nativeUtils.wpi.platforms.osxuniversal
nativeUtils.wpi.platforms.linuxx64
// `fakeplatform` (enabled using -Pusefakeplatform) forces gradle to
// use platform-specific subdirectories when -Ponly* is specified
nativeUtils.wpi.platforms.fakeplatform

// An immutable list of all wpi platforms
nativeUtils.wpi.platforms.allPlatforms

// A bunch of lists of the default arguments for platforms.
nativeUtils.wpi.defaultArguments.*


// Enable warnings for all platforms. Pass specific platforms in to enable them for just those platforms
nativeUtils.wpi.addWarnings()

// Enable warnings as errors for all platforms. Pass specific platforms in to enable them for just those platforms
// Does not enable warnings, that is still handled by the call above.
nativeUtils.wpi.addWarningsAsErrors()

```

## Java helper tasks

For projects using both Java and NativeUtils, `./gradlew generatePreloadList`
writes `build/preload/classes.txt` for `org.wpilib.util.runtime.ClassPreloader`.
Java-only plugins such as GradleRIO can apply
`org.wpilib.nativeutils.java.JavaHelpersPlugin` directly.

The task starts with every class in the main JAR and follows references through
the runtime class path, including method references and signatures. It reads
bytecode without loading the classes into Gradle. The list contains sorted,
unique binary names, one per line. For multi-release JARs, the task uses
`compileJava.options.release` when set and `compileJava.targetCompatibility`
otherwise. Set `javaVersion` on `generatePreloadList` to override this choice.

Use the task's filters to add library code reached through reflection or skip
classes whose static initializers should run later.

```groovy
generatePreloadList {
    includeClasses.add('vendor.driver.ReflectiveFactory')
    includePrefixes.add('vendor.plugins.')
    excludeClasses.add('vendor.driver.OptionalFeature')
    excludePrefixes.add('vendor.tools.')
}
```

Excluded classes stop traversal. Exact names take precedence over prefixes,
and inclusions win ties. To list every deployed class, including unreferenced
library classes, set `includeAll = true` on the task. Filters still apply.
Generating a list alone does not initialize any classes on the robot.

For JNI registration, register a task for each class with native methods.
Include the generated file in C++ after its corresponding `javac -h` header.

```groovy
tasks.register('generateUtilMethods', org.wpilib.nativeutils.java.NativeMethodsGenerationTask) {
    inputFile = compileJava.destinationDirectory.file('org/wpilib/util/WPIUtilJNI.class')
    outputFile = layout.buildDirectory.file('generated/jni/WPIUtilJNI.inc')
}
```

The generated `nativeMethods_org_wpilib_util_WPIUtilJNI` array contains the
names, JVM descriptors, and function pointers for `JNIEnv::RegisterNatives`.

## DS Documentation for Toolchain Builder

```
toolchainsPlugin {
  // Register the platforms and build types with the model
  // Default to true
  registerPlatforms = true
  registerReleaseBuildType = true
  registerDebugBuildType = true
  requireVersionedLinuxGcc = true
  linuxCCompilerExecutable = "gcc-14"
  linuxCppCompilerExecutable = "g++-14"

  // Add the systemcore compiler
  withCrossSystemcore()
  // Add the raspbian compiler
  withCrossLinuxArm64()
  // The above 2 are included with nativeUtils.addWpiNativeUtils()

  crossCompilers {
    linuxaarch64 {
        architecture = "aarch64"
        compilerPrefix = "arm-frc2019-linux-gnueabi-"
        operatingSystem = "linux"
        optional = false
    }
  }
}
```

## Adding a non standard cross compiler

Use the following to add a custom cross compiler, with the same args as the Systemcore and raspbian

```
nativeUtils.addWpiNativeUtils() // Must be called before using nativeUtils.wpi.defaultArguments

toolchainsPlugin.crossCompilers {
    linuxaarch64 {
        architecture = "aarch64"
        compilerPrefix = "aarch64-linux-gnu-"
        operatingSystem = "linux"
        optional = false
    }
}

nativeUtils.platformConfigs {
    linuxaarch64 {
        platformPath = "linux/aarch64"
        cppCompiler.args.addAll(nativeUtils.wpi.defaultArguments.linuxCrossCompilerArgs);
        cCompiler.args.addAll(nativeUtils.wpi.defaultArguments.linuxCrossCCompilerArgs);
        linker.args.addAll(nativeUtils.wpi.defaultArguments.linuxCrossLinkerArgs);
        cppCompiler.debugArgs.addAll(nativeUtils.wpi.defaultArguments.linuxCrossDebugCompilerArgs);
        cppCompiler.releaseArgs.addAll(nativeUtils.wpi.defaultArguments.linuxCrossReleaseCompilerArgs);
    }
}
```

# Using custom builds

To use a custom build of native-utils in a robot project, the build must be published, and a GradleRIO build that uses the new version must be published.

1. Update the version in `build.gradle` so that native-utils won't overwrite an existing version.
```
allprojects {
    group = "org.wpilib"
    version = "2024.3.1"
}
```
2. Execute `.\gradlew publishToMavenLocal`
3. Update native-utils version in GradleRIO ``build.gradle``: ``api 'org.wpilib:native-utils:2024.3.1'``
4. Follow the directions in the ![GradleRIO readme](https://github.com/wpilibsuite/GradleRIO/#using-gradlerio-custom-builds) for publishing a local build and using in a robot program
