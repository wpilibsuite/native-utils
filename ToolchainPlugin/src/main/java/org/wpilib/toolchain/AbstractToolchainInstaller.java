package org.wpilib.toolchain;

import de.undercouch.gradle.tasks.download.DownloadAction;
import org.gradle.internal.os.OperatingSystem;

import java.io.File;

public abstract class AbstractToolchainInstaller {

    public abstract void install();

    // Tasks supply a download action scoped to the task instead of the project.
    void install(DownloadAction downloadAction) {
        install();
    }

    public abstract boolean targets(OperatingSystem os);
    public abstract File sysrootLocation();

    public boolean installable() {
        return targets(OperatingSystem.current());
    }

}
