package org.wpilib.nativeutils

import groovy.json.JsonOutput
import org.gradle.testkit.runner.GradleRunner
import spock.lang.Specification
import spock.lang.TempDir

import static org.gradle.testkit.runner.TaskOutcome.SUCCESS

class ConfigurationCacheTest extends Specification {
  @TempDir File projectDir

  def "toolchain discovery and vendor installation can reuse configuration"() {
    given:
    new File(projectDir, 'settings.gradle').text = "rootProject.name = 'sample'"
    new File(projectDir, 'build.gradle').text = '''
      plugins {
        id 'cpp'
        id 'org.wpilib.NativeUtils'
      }
      apply plugin: org.wpilib.nativeutils.vendordeps.WPIVendorDepsPlugin
      nativeUtils.withCrossSystemcore()
      wpiVendorDeps.wpilibHome = layout.projectDirectory.dir('wpilib')
    '''
    def source = new File(projectDir, 'wpilib/vendordeps/Example.json')
    source.parentFile.mkdirs()
    source.text = '{"fileName":"Example.json","version":"1"}'
    def runner = GradleRunner.create().withProjectDir(projectDir).withPluginClasspath()
        .withArguments('explainToolchains', 'vendordep', '--url=FIRSTLOCAL/Example.json',
                       '-Pnativeutils.vendordep.folder.path=custom', '-Ptoolchain-optional-systemcore',
                       '--offline', '--configuration-cache', '--configuration-cache-problems=fail')

    when:
    runner.build()
    source.text = '{"fileName":"Example.json","version":"2"}'
    def result = runner.build()

    then:
    result.output.contains('Configuration cache entry reused')
    result.task(':explainToolchains').outcome == SUCCESS
    result.task(':vendordep').outcome == SUCCESS
    new File(projectDir, 'custom/Example.json').text == source.text
  }

  def "vendordep #option honors a folder set after task realization"() {
    given:
    new File(projectDir, 'settings.gradle').text = "rootProject.name = 'sample'"
    new File(projectDir, 'build.gradle').text = '''
      plugins { id 'org.wpilib.NativeUtils' apply false }
      apply plugin: org.wpilib.nativeutils.vendordeps.WPIVendorDepsPlugin
      wpiVendorDeps.wpilibHome = layout.projectDirectory.dir('wpilib')
      tasks.getByName('vendordep')
      ext['nativeutils.vendordep.folder.path'] = 'custom'
    '''
    def source = new File(projectDir, 'wpilib/vendordeps/Example.json')
    def custom = new File(projectDir, 'custom/Example.json')
    def original = new File(projectDir, 'vendordeps/Example.json')
    [source, custom, original].each { it.parentFile.mkdirs() }
    def json = { version ->
      JsonOutput.toJson([fileName: source.name, jsonUrl: source.toURI().toString(), version: version])
    }
    original.text = json('1')
    custom.text = original.text
    source.text = json('2')
    def runner = GradleRunner.create().withProjectDir(projectDir).withPluginClasspath()
        .withArguments('vendordep', option, '--configuration-cache', '--configuration-cache-problems=fail')

    when:
    runner.build()

    then:
    original.text == json('1')
    custom.text == source.text

    when:
    source.text = json('3')
    def result = runner.build()

    then:
    result.output.contains('Configuration cache entry reused')
    original.text == json('1')
    custom.text == source.text

    where:
    option << ['--url=FIRSTLOCAL/Example.json', '--update']
  }

  def "vendor updates use an independent download for every file on cache reuse"() {
    given:
    new File(projectDir, 'settings.gradle').text = "rootProject.name = 'sample'"
    new File(projectDir, 'build.gradle').text = '''
      plugins { id 'org.wpilib.NativeUtils' apply false }
      apply plugin: org.wpilib.nativeutils.vendordeps.WPIVendorDepsPlugin
    '''
    def destination = new File(projectDir, 'vendordeps')
    destination.mkdirs()
    def sources = ['One.json', 'Two.json'].collect { new File(projectDir, it) }
    sources.each { source ->
      def url = source.toURI().toString()
      new File(destination, source.name).text = JsonOutput.toJson([jsonUrl: url])
      source.text = JsonOutput.toJson([jsonUrl: url, version: '1'])
    }
    def runner = GradleRunner.create().withProjectDir(projectDir).withPluginClasspath()
        .withArguments('vendordep', '--update', '--configuration-cache', '--configuration-cache-problems=fail')

    when:
    runner.build()
    sources.each { it.text = JsonOutput.toJson([jsonUrl: it.toURI().toString(), version: '2']) }
    def result = runner.build()

    then:
    result.output.contains('Configuration cache entry reused')
    sources.every { new File(destination, it.name).text == it.text }
  }

  def "vendor updates see files created by a prerequisite task"() {
    given:
    new File(projectDir, 'settings.gradle').text = "rootProject.name = 'sample'"
    new File(projectDir, 'build.gradle').text = '''
      plugins { id 'org.wpilib.NativeUtils' apply false }
      apply plugin: org.wpilib.nativeutils.vendordeps.WPIVendorDepsPlugin
      tasks.register('seed', Copy) {
        from 'seed'
        into 'vendordeps'
      }
      tasks.named('vendordep') { dependsOn 'seed' }
    '''
    def seed = new File(projectDir, 'seed')
    seed.mkdirs()
    def source = new File(projectDir, 'Example.json')
    def url = source.toURI().toString()
    source.text = JsonOutput.toJson([jsonUrl: url, version: '2'])
    new File(seed, 'One.json').text = JsonOutput.toJson([jsonUrl: url, version: '1'])
    def runner = GradleRunner.create().withProjectDir(projectDir).withPluginClasspath()
        .withArguments('vendordep', '--update', '--configuration-cache', '--configuration-cache-problems=fail')

    when:
    runner.build()

    then:
    new File(projectDir, 'vendordeps/One.json').text == source.text

    when:
    new File(seed, 'Two.json').text = JsonOutput.toJson([jsonUrl: url, version: '1'])
    def result = runner.build()

    then:
    result.output.contains('Configuration cache entry reused')
    new File(projectDir, 'vendordeps/Two.json').text == source.text
  }

  def "installer graph is cacheable without installing a toolchain"() {
    given:
    new File(projectDir, 'settings.gradle').text = "rootProject.name = 'sample'"
    new File(projectDir, 'build.gradle').text = '''
      plugins {
        id 'cpp'
        id 'org.wpilib.NativeUtils'
      }
      nativeUtils.withCrossSystemcore()
    '''
    def runner = GradleRunner.create().withProjectDir(projectDir).withPluginClasspath()
        .withArguments('installSystemcoreToolchain', '--dry-run', '--offline',
                       '--configuration-cache', '--configuration-cache-problems=fail')

    when:
    runner.build()
    def result = runner.build()

    then:
    result.output.contains('Configuration cache entry reused')
  }
}
