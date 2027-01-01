package org.wpilib.nativeutils.java;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Generates registration tables using the JNI names declared by javac -h. */
public class NativeMethodsGenerator {
  private static String mangle(String name) {
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < name.length(); i++) {
      char ch = name.charAt(i);
      switch (ch) {
        case '/' -> out.append('_');
        case '_' -> out.append("_1");
        case ';' -> out.append("_2");
        case '[' -> out.append("_3");
        default -> {
          if (ch < 128 && Character.isLetterOrDigit(ch)) {
            out.append(ch);
          } else {
            out.append(String.format("_0%04x", (int) ch));
          }
        }
      }
    }
    return out.toString();
  }

  private static String jniStringLiteral(String value) throws IOException {
    // RegisterNatives expects modified UTF-8. Skip the length prefix written by writeUTF.
    var buffer = new ByteArrayOutputStream();
    new DataOutputStream(buffer).writeUTF(value);
    byte[] bytes = buffer.toByteArray();
    var literal = new StringBuilder("\"");
    for (int i = Short.BYTES; i < bytes.length; i++) {
      int b = Byte.toUnsignedInt(bytes[i]);
      if (b >= ' ' && b <= '~' && b != '"' && b != '\\') {
        literal.append((char) b);
      } else {
        // Three-digit octal escapes cannot consume a following digit in the identifier.
        literal.append(String.format("\\%03o", b));
      }
    }
    return literal.append('"').toString();
  }

  public List<String> generate(Path filename) throws IOException {
    var reader = new ClassReader(Files.readAllBytes(filename));
    Map<String, List<String>> methods = new TreeMap<>();
    reader.accept(new ClassVisitor(Opcodes.ASM9) {
      @Override
      public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
          String[] exceptions) {
        if ((access & Opcodes.ACC_NATIVE) != 0) {
          methods.computeIfAbsent(name, key -> new ArrayList<>()).add(descriptor);
        }
        return null;
      }
    }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

    if (methods.isEmpty()) {
      throw new IllegalArgumentException("No native methods in " + filename);
    }
    String className = mangle(reader.getClassName());
    List<String> out = new ArrayList<>();
    out.add("static const JNINativeMethod nativeMethods_" + className + "[] = {");
    for (var entry : methods.entrySet()) {
      String name = entry.getKey();
      var descriptors = entry.getValue();
      String symbol = "Java_" + className + "_" + mangle(name);
      String nameLiteral = jniStringLiteral(name);
      for (String descriptor : descriptors) {
        // Only overloaded native methods use the long name, which excludes the return type.
        String suffix = descriptors.size() == 1 ? "" : "__" + mangle(descriptor.substring(1, descriptor.indexOf(')')));
        out.add("  { const_cast<char*>(" + nameLiteral + "), const_cast<char*>(" + jniStringLiteral(descriptor)
            + "), reinterpret_cast<void*>(" + symbol + suffix + ") },");
      }
    }
    out.add("};");
    return out;
  }
}
