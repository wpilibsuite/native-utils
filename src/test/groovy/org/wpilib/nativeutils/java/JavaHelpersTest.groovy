package org.wpilib.nativeutils.java

import org.gradle.testkit.runner.GradleRunner
import spock.lang.Specification
import spock.lang.TempDir

import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import java.util.jar.Manifest
import java.util.zip.ZipException

import static org.gradle.testkit.runner.TaskOutcome.SUCCESS
import static org.gradle.testkit.runner.TaskOutcome.UP_TO_DATE

class JavaHelpersTest extends Specification {
  @TempDir File projectDir

  private File write(String path, String contents) {
    def file = new File(projectDir, path)
    file.parentFile.mkdirs()
    file.setText(contents, 'UTF-8')
    file
  }

  private def build(String... tasks) {
    GradleRunner.create().withProjectDir(projectDir).withPluginClasspath()
        .withArguments(['--offline', '--configuration-cache', '--configuration-cache-problems=fail', *tasks])
        .build()
  }

  def "lists the packaged application and runtime jars, including unreferenced classes"() {
    given:
    write('settings.gradle', "rootProject.name = 'robot'\ninclude 'driver'")
    write('build.gradle', '''
      plugins {
        id 'org.wpilib.NativeUtils' apply false
        id 'application'
      }
      apply plugin: org.wpilib.nativeutils.java.JavaHelpersPlugin
      dependencies {
        runtimeOnly files('robot-config.json')
        runtimeOnly project(':driver')
      }
      jar { exclude '**/NotDeployed.class' }
      generatePreloadList { includeAll = true }
    ''')
    write('robot-config.json', '{}')
    write('driver/build.gradle', "plugins { id 'java' }")
    write('src/main/java/Main.java', '''
      package first.team0000.robot;
      class Main {}
      class Robot { static class Inner {} }
      class NotDeployed {}
    ''')
    write('src/test/java/TestOnly.java', 'class TestOnly {}')
    def library = write('driver/src/main/java/Driver.java', 'package org.wpilib.drivers; class Driver {}')
    def output = new File(projectDir, 'build/preload/classes.txt')

    when:
    def first = build('generatePreloadList')
    def repeat = build('generatePreloadList')

    then:
    first.task(':jar').outcome == SUCCESS
    first.task(':driver:jar').outcome == SUCCESS
    first.task(':generatePreloadList').outcome == SUCCESS
    repeat.output.contains('Configuration cache entry reused')
    repeat.task(':generatePreloadList').outcome == UP_TO_DATE
    output.readLines() == ['first.team0000.robot.Main', 'first.team0000.robot.Robot',
                           'first.team0000.robot.Robot$Inner', 'org.wpilib.drivers.Driver']

    when:
    library.text = 'package org.wpilib.drivers; class Replacement {}'

    then:
    build('generatePreloadList').task(':generatePreloadList').outcome == SUCCESS
    output.readLines().last() == 'org.wpilib.drivers.Replacement'
    !output.text.contains('Driver')
  }

  def "follows bytecode references from every robot class without loading unused libraries"() {
    given:
    write('settings.gradle', "rootProject.name = 'robot'\ninclude 'driver'")
    write('build.gradle', '''
      plugins {
        id 'cpp'
        id 'org.wpilib.NativeUtils'
        id 'java'
      }
      dependencies { implementation project(':driver') }
      generatePreloadList {
        includeClasses.add('vendor.Reflective')
        excludeClasses.add('vendor/Excluded')
      }
    ''')
    write('driver/build.gradle', "plugins { id 'java' }")
    write('driver/src/main/java/Factory.java', '''
      package vendor;
      public abstract class Factory implements Device {
        static { if (true) throw new AssertionError("Do not load in Gradle"); }
        public static void create() {}
      }
      interface Device { Result[][] measure(Input value); }
      class Input { Factory cycle; }
      class Result {}
      class Reflective { Additional dependency; }
      class Additional {}
      class Unused {}
    ''')
    write('driver/src/main/java/Excluded.java', 'package vendor; public class Excluded { Unused unused; }')
    write('src/main/java/Main.java', '''
      package first;
      class Main {}
      class Robot {
        Runnable callback = vendor.Factory::create;
        vendor.Excluded field;
      }
    ''')
    def output = new File(projectDir, 'build/preload/classes.txt')

    expect:
    build('generatePreloadList').task(':generatePreloadList').outcome == SUCCESS
    output.readLines() == ['first.Main', 'first.Robot', 'vendor.Additional', 'vendor.Device',
                           'vendor.Factory', 'vendor.Input', 'vendor.Reflective', 'vendor.Result']
  }

  def "reports corrupt archives on the runtime classpath"() {
    when:
    new PreloadScanner(17).withCloseable { scanner ->
      scanner.addClassPath([write('broken.jar', 'not a jar')], false)
    }

    then:
    thrown(ZipException)
  }

  def "follows the multi-release implementation selected by compileJava's release"() {
    given:
    write('settings.gradle', "rootProject.name = 'robot'\ninclude 'driver'")
    write('build.gradle', '''
      plugins {
        id 'org.wpilib.NativeUtils' apply false
        id 'java'
      }
      apply plugin: org.wpilib.nativeutils.java.JavaHelpersPlugin
      compileJava.options.release = 11
      dependencies { implementation project(':driver') }
    ''')
    write('driver/build.gradle', '''
      plugins { id 'java' }
      sourceSets { java17 }
      compileJava.options.release = 11
      compileJava17Java.options.release = 17
      jar {
        manifest.attributes 'Multi-Release': 'true'
        into('META-INF/versions/17') { from sourceSets.java17.output }
      }
    ''')
    write('driver/src/main/java/Driver.java', 'package vendor; public class Driver { Legacy value; } class Legacy {}')
    write('driver/src/java17/java/Driver.java', 'package vendor; public class Driver { Modern value; } class Modern {}')
    write('src/main/java/Main.java', 'class Main { vendor.Driver driver; }')

    expect:
    build('generatePreloadList').task(':generatePreloadList').outcome == SUCCESS
    new File(projectDir, 'build/preload/classes.txt').readLines() == ['Main', 'vendor.Driver', 'vendor.Legacy']
  }

  def "filters directories and multi-release jars using binary names"() {
    given:
    write('settings.gradle', "rootProject.name = 'filters'")
    write('build.gradle', '''
      plugins {
        id 'java'
        id 'cpp'
        id 'org.wpilib.NativeUtils'
      }
      compileJava.options.release = 11
      generatePreloadList {
        classPath.setFrom(files('classes', 'vendor.jar'))
        includeAll = true
        javaVersion = 17
        excludePrefixes.add('vendor/')
        includePrefixes.add('vendor.safe.')
        excludeClasses.add('vendor.safe.Hidden')
        includeClasses.addAll('vendor/Explicit', 'missing.Class')
      }
    ''')
    write('classes/Robot.class', '')
    write('classes/org/wpilib/Robot$Nested.class', '')
    write('classes/module-info.class', '')
    write('classes/pkg/package-info.class', '')
    def manifest = new Manifest()
    manifest.mainAttributes.putValue('Manifest-Version', '1.0')
    manifest.mainAttributes.putValue('Multi-Release', 'true')
    new JarOutputStream(new File(projectDir, 'vendor.jar').newOutputStream(), manifest).withCloseable { jar ->
      ['Robot.class', 'module-info.class', 'META-INF/data.class', 'vendor/Explicit.class',
       'vendor/Hidden.class', 'vendor/safe/Hidden.class', 'vendor/safe/Visible.class',
       'META-INF/versions/17/Robot.class', 'META-INF/versions/17/Current.class',
       'META-INF/versions/21/Future.class'].each { jar.putNextEntry(new JarEntry(it)) }
    }

    expect:
    build('generatePreloadList').task(':generatePreloadList').outcome == SUCCESS
    new File(projectDir, 'build/preload/classes.txt').readLines() ==
        ['Current', 'Robot', 'org.wpilib.Robot$Nested', 'vendor.Explicit', 'vendor.safe.Visible']
  }

  def "JNI registration uses javac symbols and unmodified JVM descriptors"() {
    given:
    write('settings.gradle', "rootProject.name = 'jni'")
    write('build.gradle', '''
      plugins {
        id 'java'
        id 'cpp'
        id 'org.wpilib.NativeUtils'
      }
      tasks.register('generateNativeMethods', org.wpilib.nativeutils.java.NativeMethodsGenerationTask) {
        inputFile = compileJava.destinationDirectory.file('org/wpilib/util/Outer$My_JNI.class')
        outputFile = layout.buildDirectory.file('generated/registration.inc')
      }
      compileJava.options.encoding = 'UTF-8'
    ''')
    write('src/main/java/Outer.java', '''
      package org.wpilib.util;
      public class Outer {
        static class Type\uD801\uDC00 {}
        static class My_JNI {
          native int[] read(int[][] values, String label);
          native boolean read();
          native void send\uD801\uDC007(Type\uD801\uDC00 value);
          native void write_é();
          void write_é(int i) {}
          static void helper() {}
        }
      }
    ''')

    when:
    def result = build('generateNativeMethods')
    def table = new File(projectDir, 'build/generated/registration.inc').getText('UTF-8')
    def header = new File(projectDir, 'build/generated/sources/headers/java/main/org_wpilib_util_Outer_My_JNI.h').text
    def symbols = (table =~ /Java_\w+/).findAll()

    then:
    result.task(':compileJava').outcome == SUCCESS
    result.task(':generateNativeMethods').outcome == SUCCESS
    table.startsWith('static const JNINativeMethod nativeMethods_org_wpilib_util_Outer_00024My_1JNI[]')
    table.contains('const_cast<char*>("([[ILjava/lang/String;)[I")')
    table.contains('const_cast<char*>("()Z")')
    // U+10400 is encoded as two three-byte surrogates in JNI modified UTF-8.
    table.contains('const_cast<char*>("send\\355\\240\\201\\355\\260\\2007")')
    table.contains('const_cast<char*>("(Lorg/wpilib/util/Outer$Type\\355\\240\\201\\355\\260\\200;)V")')
    table.contains('const_cast<char*>("write_\\303\\251")')
    !table.contains('helper')
    symbols == ['Java_org_wpilib_util_Outer_00024My_1JNI_read___3_3ILjava_lang_String_2',
                'Java_org_wpilib_util_Outer_00024My_1JNI_read__',
                'Java_org_wpilib_util_Outer_00024My_1JNI_send_0d801_0dc007',
                'Java_org_wpilib_util_Outer_00024My_1JNI_write_1_000e9']
    symbols as Set == (header =~ /Java_\w+/).findAll() as Set
    build('generateNativeMethods').task(':generateNativeMethods').outcome == UP_TO_DATE
  }
}
