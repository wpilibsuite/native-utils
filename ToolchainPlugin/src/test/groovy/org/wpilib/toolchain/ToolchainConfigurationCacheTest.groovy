package org.wpilib.toolchain

import javax.inject.Inject

import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.FileSystemOperations
import org.gradle.testkit.runner.GradleRunner
import org.wpilib.toolchain.DefaultToolchainInstaller.ToolchainInstallerOptions
import spock.lang.Requires
import spock.lang.Specification
import spock.lang.TempDir

class ToolchainConfigurationCacheTest extends Specification {
  @TempDir File projectDir
  File buildFile

  def setup() {
    new File(projectDir, 'settings.gradle').text = "rootProject.name = 'sample'"
    buildFile = new File(projectDir, 'build.gradle')
    buildFile.text = '''
      import org.wpilib.toolchain.*
      import org.wpilib.toolchain.DefaultToolchainInstaller.ToolchainInstallerOptions

      plugins {
        id 'cpp'
        id 'org.wpilib.Toolchain'
      }
      def descriptor = new ToolchainDescriptor(project, 'sample', 'sampleGcc', objects.property(Boolean).value(true))
      descriptor.versionLow.set('14.3.0')
      descriptor.versionHigh.set('14.3.0')
      toolchainsPlugin.toolchainDescriptors.add(descriptor)

      def options = new ToolchainInstallerOptions()
      options.project = project
      options.os = org.gradle.internal.os.OperatingSystem.current()
      options.sourceProvider = providers.provider { file('unused.tgz').toURI().toURL() }
      options.installDirProvider = providers.provider { file('unused') }
      descriptor.installers.add(objects.newInstance(CustomInstaller, options))
    '''
  }

  private GradleRunner createRunner(String task) {
    def runner = GradleRunner.create().withProjectDir(projectDir).withPluginClasspath()
        .withArguments(task, '--offline', '--configuration-cache', '--configuration-cache-problems=fail')
    // Load the subclass alongside the plugin when Gradle restores the cached task.
    def testClasses = new File(CustomInstaller.protectionDomain.codeSource.location.toURI())
    return runner.withPluginClasspath(runner.pluginClasspath + testClasses)
  }

  @Requires({ !os.windows })
  def "changing the GCC version at the same path invalidates toolchain discovery"() {
    given:
    buildFile << '''
      descriptor.discoverers.add(ToolchainDiscoverer.createProperty('fixture', descriptor,
          providers.provider { file('compiler') }, { tool -> tool }, project))
    '''
    def compiler = new File(projectDir, 'compiler/bin/g++')
    compiler.parentFile.mkdirs()
    writeCompiler(compiler, 0)
    def explain = createRunner('explainToolchains')
    def install = createRunner('installSampleToolchain')

    expect:
    explain.build().output.contains('Version: 14.3.0')
    explain.build().output.contains('Configuration cache entry reused')
    install.build().output.contains('Valid Toolchain found! fixture')

    when:
    writeCompiler(compiler, 1)

    then:
    explain.build().output.contains('sample: Not Found')
    install.build().output.contains('Custom installer called')
  }

  // Emulate GCC's version query and the preprocessor macros Gradle uses for metadata.
  private static void writeCompiler(File compiler, int patch) {
    compiler.text = """#!/bin/sh
      case "\$1" in
        -dump*) echo 14.3.$patch ;;
        *)
          echo '#define __GNUC__ 14'
          echo '#define __GNUC_MINOR__ 3'
          echo '#define __GNUC_PATCHLEVEL__ $patch'
          echo '#define __x86_64__ 1'
          echo 'gcc version 14.3.$patch' >&2 ;;
      esac
    """
    assert compiler.setExecutable(true)
  }

  def "the install task calls the public install override on a default installer subclass"() {
    given:
    def runner = createRunner('installSampleToolchain')

    when:
    def first = runner.build()
    def second = runner.build()

    then:
    first.output.contains('Custom installer called')
    second.output.contains('Configuration cache entry reused')
    second.output.contains('Custom installer called')
  }
}

class CustomInstaller extends DefaultToolchainInstaller {
  @Inject
  CustomInstaller(ToolchainInstallerOptions options, FileSystemOperations fs, ArchiveOperations archives) {
    super(options, fs, archives)
  }

  @Override
  void install() { println 'Custom installer called' }
}
