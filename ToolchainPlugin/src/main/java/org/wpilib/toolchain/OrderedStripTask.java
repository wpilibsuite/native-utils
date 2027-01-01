package org.wpilib.toolchain;

import java.io.File;
import java.util.List;

import javax.inject.Inject;

import org.gradle.api.Action;
import org.gradle.api.Task;
import org.gradle.api.provider.Provider;
import org.gradle.nativeplatform.NativeBinarySpec;
import org.gradle.nativeplatform.tasks.AbstractLinkTask;
import org.gradle.process.ExecOperations;

import org.wpilib.deployutils.log.ETLogger;
import org.wpilib.deployutils.log.ETLoggerFactory;

public class OrderedStripTask implements Action<Task> {

    // Model references are available for configuration only. The link action uses providers below.
    public final transient ToolchainExtension tcExt;
    public final transient NativeBinarySpec binary;
    public final transient AbstractLinkTask linkTask;
    public final transient GccExtension gcc;
    public final ExecOperations operations;
    private final Provider<Boolean> excluded;
    private final Provider<File> objcopyTool;
    private final Provider<File> stripTool;
    private boolean performStripAll = false;
    private boolean performDebugStrip = false;


    public boolean getPerformStripAll() {
        return performStripAll;
    }

    public void setPerformStripAll(boolean stripAll) {
        performStripAll = stripAll;
    }

    public boolean getPerformDebugStrip() {
        return performDebugStrip;
    }

    public void setPerformDebugStrip(boolean stripDebug) {
        performDebugStrip = stripDebug;
    }

    @Inject
    public OrderedStripTask(ToolchainExtension tcExt, NativeBinarySpec binary, AbstractLinkTask linkTask, GccExtension gcc, ExecOperations operations) {
        this.tcExt = tcExt;
        this.binary = binary;
        this.linkTask = linkTask;
        this.operations = operations;
        this.gcc = gcc;
        var providers = linkTask.getProject().getProviders();
        excluded = providers.provider(() -> {
            List<String> excludes = tcExt.getStripExcludeComponentsForPlatform(binary.getTargetPlatform().getName());
            return excludes != null && excludes.contains(binary.getComponent().getName());
        });
        objcopyTool = providers.provider(() -> findTool(gcc, "objcopy"));
        stripTool = providers.provider(() -> findTool(gcc, "strip"));
    }

    private static File findTool(GccExtension gcc, String tool) {
        ToolchainDiscoverer discoverer = gcc.getDiscoverer();
        return discoverer == null ? null : discoverer.tool(tool).orElse(null);
    }

    @Override
    public void execute(Task task) {
        if (!performDebugStrip || excluded.get()) {
            return;
        }

        File mainFile = ((AbstractLinkTask) task).getLinkedFile().get().getAsFile();

        if (mainFile.exists()) {
            String mainFileStr = mainFile.toString();
            String debugFile = mainFileStr + ".debug";

            if (!objcopyTool.isPresent() || !stripTool.isPresent()) {
                ETLogger logger = ETLoggerFactory.INSTANCE.create("NativeBinaryStrip");
                logger.logError("Failed to strip binaries because of unknown tool objcopy and strip");
                return;
            }

            String objcopy = objcopyTool.get().toString();
            String strip = stripTool.get().toString();

            operations.exec((ex) -> {
                ex.commandLine(objcopy, "--only-keep-debug", mainFileStr, debugFile);
            });
            operations.exec((ex) -> {
                ex.commandLine(strip, "-g", mainFileStr);
            });
            operations.exec((ex) -> {
                ex.commandLine(objcopy, "--add-gnu-debuglink=" + debugFile, mainFileStr);
            });
            if (performStripAll) {
                operations.exec((ex) -> {
                    ex.commandLine(strip, "--strip-all", "--discard-all", mainFileStr);
                });
            }
        }
    }
}
