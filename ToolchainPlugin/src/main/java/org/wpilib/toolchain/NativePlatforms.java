package org.wpilib.toolchain;

import java.io.ByteArrayOutputStream;
import java.util.function.Supplier;

import org.gradle.api.provider.ProviderFactory;
import org.gradle.internal.os.OperatingSystem;
import org.gradle.process.ExecOperations;

public class NativePlatforms {
    public static final String desktop = desktopOS() + desktopArch();
    public static final String systemcore = "linuxsystemcore";
    public static final String linuxarm64 = "linuxarm64";
    public static final String fakeplatform = "fakeplatform";

    public static final String arm64arch = "arm64";
    public static final String x64arch = "x86-64";
    public static final String x86arch = "x86";

    public static String desktopArch() {
        if (OperatingSystem.current().isMacOsX()) {
            return "universal";
        }
        return desktopArchDirect();
    }

    public static String desktopArchDirect() {
        String arch = System.getProperty("os.arch");
        if (arch.equals("arm64") || arch.equals("aarch64")) {
            return arm64arch;
        }
        return (arch.equals("amd64") || arch.equals("x86_64")) ? x64arch : x86arch;
    }

    public static String desktopPlatformArch(ExecOperations operations) {
        return desktopPlatformArch(() -> {
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            operations.exec(spec -> {
                spec.commandLine("sysctl", "-in", "sysctl.proc_translated");
                spec.setStandardOutput(os);
                spec.setIgnoreExitValue(true);
            });
            return os.toString();
        });
    }

    public static String desktopPlatformArch(ProviderFactory providers) {
        return desktopPlatformArch(() -> providers.exec(spec -> {
            spec.commandLine("sysctl", "-in", "sysctl.proc_translated");
            spec.setIgnoreExitValue(true);
        }).getStandardOutput().getAsText().get());
    }

    private static String desktopPlatformArch(Supplier<String> translated) {
        if (OperatingSystem.current().isWindows()) {
            String arch = System.getenv("PROCESSOR_ARCHITECTURE");
            String wow64Arch = System.getenv("PROCESSOR_ARCHITEW6432");
            return arch != null && arch.endsWith("64") || wow64Arch != null && wow64Arch.endsWith("64") ? "x86-64" : "x86";
        } else if (OperatingSystem.current().isMacOsX()) {
            String desktop = desktopArchDirect();
            if (desktop.equals("x86-64")) {
                String isTranslated = translated.get().trim();
                return isTranslated.equals("1") ? "arm64" : desktop;
            } else {
                return desktop;
            }
        } else {
            return desktopArch();
        }
    }

    public static String desktopOS() {
        return OperatingSystem.current().isWindows() ? "windows" : OperatingSystem.current().isMacOsX() ? "osx" : "linux";
    }
}
