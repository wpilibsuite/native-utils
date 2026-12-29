package org.wpilib.toolchain;

import javax.inject.Inject;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.internal.os.OperatingSystem;

import de.undercouch.gradle.tasks.download.DownloadAction;

public class InstallToolchainTask extends DefaultTask {

    private transient ToolchainDescriptorBase desc;
    private String descriptorName;
    private Provider<String> discovered;
    private Provider<AbstractToolchainInstaller> installerProvider;
    private final DownloadAction downloadAction;
    private final boolean forceInstall;

    @Inject
    public InstallToolchainTask(Project project) {
        downloadAction = new DownloadAction(project, this);
        forceInstall = project.hasProperty("toolchain-install-force");
    }

    public boolean requiresInstall() {
        return forceInstall || !discovered.isPresent();
    }

    public void setDescriptor(ToolchainDescriptorBase desc) {
        this.desc = desc;
        descriptorName = desc.getName();
        discovered = getProject().provider(() -> {
            ToolchainDiscoverer toolchain = desc.discover();
            return toolchain == null ? null : toolchain.getName();
        });
        installerProvider = getProject().provider(desc::getInstaller);
    }

    @Internal
    public ToolchainDescriptorBase getDescriptor() {
        return desc;
    }

    @Internal
    public String getDescriptorName() {
        return descriptorName;
    }

    @TaskAction
    public void install() {
        AbstractToolchainInstaller installer = installerProvider.getOrNull();

        if (installer == null) {
            throw new GradleException("No Toolchain Installers exist for " + descriptorName + " on platform " + OperatingSystem.current().getName());
        } else if (requiresInstall()) {
            installer.install(downloadAction);
        } else {
            System.out.println("Valid Toolchain found! " + discovered.get());
            System.out.println("Force re-install with -Ptoolchain-install-force");
        }
    }

}
