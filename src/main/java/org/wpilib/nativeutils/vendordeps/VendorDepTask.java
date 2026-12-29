package org.wpilib.nativeutils.vendordeps;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.Directory;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.options.Option;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import de.undercouch.gradle.tasks.download.DownloadAction;
import org.wpilib.nativeutils.vendordeps.WPIVendorDepsExtension.JsonDependency;

/**
 * A task type for downloading vendordep JSON files from the vendor URL.
 */
public class VendorDepTask extends DefaultTask {
    private String url;
    private boolean update;
    private final DownloadAction downloadAction = new DownloadAction(getProject(), this);
    private final Provider<Directory> localCache = getProject().getExtensions()
            .getByType(WPIVendorDepsExtension.class).getWpilibHome().dir("vendordeps");
    private final File destination;
    private final Provider<Map<File, DownloadAction>> updates;

    public VendorDepTask() {
        Object folder = getProject().findProperty(WPIVendorDepsExtension.NATIVEUTILS_VENDOR_FOLDER_PROPERTY);
        destination = getProject().file(folder != null ? folder : WPIVendorDepsExtension.DEFAULT_VENDORDEPS_FOLDER_NAME);

        // Each DownloadAction accumulates its sources. Prepare one per file, tracking
        // directory membership while reading the actual URLs only when executing.
        var project = getProject();
        updates = project.provider(() -> {
            Map<File, DownloadAction> actions = new LinkedHashMap<>();
            if (update) {
                File[] files = destination.listFiles();
                if (files == null) {
                    return null;
                }
                for (File file : files) {
                    actions.put(file, new DownloadAction(project, this));
                }
            }
            return actions;
        });
    }

    @Option(option = "url", description = "The vendordep JSON URL or path")
    public void setURL(String url) {
        this.url = url;
    }

    @Option(option = "update", description = "Update the existing vendordeps")
    public void update() {
      update = true;
    }

    /**
     * Installs the JSON file
     * @throws ExecutionException if completed exceptionally
     * @throws InterruptedException if cancelled
     * @throws IOException if the download fails
     */
    @TaskAction
    public void install() throws IOException, InterruptedException, ExecutionException {
        if (update) {
          Gson gson = new GsonBuilder().create();
          var vendordeps = updates.getOrNull();
          if (vendordeps != null) {
            for (var entry : vendordeps.entrySet()) {
              File vendordep = entry.getKey();
              getLogger().info("Remotely fetching " + vendordep.toString());
              String jsonUrl;
              try (BufferedReader reader = Files.newBufferedReader(vendordep.toPath())) {
                jsonUrl = gson.fromJson(reader, JsonDependency.class).jsonUrl;
              }
              if (jsonUrl != null) {
                downloadRemote(entry.getValue(), jsonUrl, vendordep);
              } else {
                getLogger().warn("Couldn't get jsonUrl for " + vendordep);
              }
            }
          } else {
            getLogger().warn("Couldn't update vendordeps, invalid directory.");
          }
        } else {
          String filename = findFileName(url);
          Files.createDirectories(destination.toPath());
          Path dest = destination.toPath().resolve(filename);
          if (url.startsWith("FIRSTLOCAL/")) {
              getLogger().info("Locally fetching " + filename);
              copyLocal(filename, dest);
          } else {
              getLogger().info("Remotely fetching " + filename);
              downloadRemote(downloadAction, url, dest.toFile());
          }

          var destString = dest.toString();
          String newFilename;
          try (BufferedReader reader = Files.newBufferedReader(dest)) {
              newFilename = new GsonBuilder().create().fromJson(reader, JsonDependency.class).fileName;
              if (newFilename == null) {
                getLogger().warn("Couldn't find fileName field in " + destString + "\n Aborting");
                return;
              }
          } catch (IOException e) {
              throw new RuntimeException(e);
          }
          File file = dest.toFile();
          File newFile = new File(destination, newFilename);
          boolean didRename = file.renameTo(newFile);
          if (didRename) {
            getLogger().info("Succesfully renamed " + file.toString() + " to " + newFile.toString());
          } else {
            getLogger().warn("Failed to rename file " + file.toString() + " to " + newFile.toString());
          }
        }
    }

    /**
     * Find the name of the JSON file.
     * @param inputUrl the vendor JSON URL
     * @return the name of the JSON file, with the `.json` suffix
     */
    private static String findFileName(String inputUrl) {
        if (inputUrl == null) {
            throw new IllegalArgumentException(
                    "No valid vendor JSON URL was entered. Try the following:\n\tgradlew vendordep --url=<insert_url_here>\n" +
                            "Use either a URL to fetch a remote JSON file or `FIRSTLOCAL/Filename.json` to fetch from the local wpilib folder."
            );
        }
        int lastUrlSeparator = inputUrl.lastIndexOf('/');
        if (lastUrlSeparator == -1) {
            throw new IllegalArgumentException(
                    "Invalid vendor JSON URL was entered. Try the following:\n\tgradlew vendordep --url=<insert_url_here>\n" +
                            "Use either a URL to fetch a remote JSON file or `FIRSTLOCAL/Filename.json` to fetch from the local wpilib folder."
            );
        }
        return inputUrl.substring(lastUrlSeparator + 1);
    }

    /**
     * Fetch and copy a vendor JSON from `WPILIBHOME/vendordeps`
     * @param filename the vendor JSON file name
     * @param dest the destination file
     */
    private void copyLocal(String filename, Path dest) {
        File localFolder = localCache.get().getAsFile();
        if (!localFolder.isDirectory()) {
            getLogger().error("For some reason " + localFolder + " is not a folder");
            return;
        }

        File[] matches = localFolder.listFiles((dir, name) -> {
            return name.equals(filename);
        });

        // no matches means that source file doesn't exist
        if (matches.length < 1) {
            getLogger().error("Vendordep file " + filename + " was not found in local wpilib vendordep folder (" + localFolder + ").");
            return;
        }

        // only one match could have been found
        Path src = matches[0].toPath();
        getLogger().info("Copying file " + filename + " from " + src.toString() + " to " + dest.toString());
        try {
            if (dest.toFile().exists()) {
                getLogger().warn("Destination file " + filename + " exists and is being overwritten.");
            }
            Path result = Files.copy(src, dest, StandardCopyOption.REPLACE_EXISTING);
            getLogger().info("Successfully copied " + filename + " to " + result);
        } catch (IOException ex) {
            getLogger().error(ex.toString());
        }
    }

    /**
     * Download a vendor JSON file from a URL
     * @param downloadAction the task-scoped download for this file
     * @param url the source URL
     * @param dest the destination file
     * @throws ExecutionException if completed exceptionally
     * @throws InterruptedException if cancelled
     * @throws IOException if the download fails
     */
    private static void downloadRemote(DownloadAction downloadAction, String url, File dest)
            throws IOException, InterruptedException, ExecutionException {
        downloadAction.src(url);
        downloadAction.dest(dest);
        downloadAction.execute().get();
    }
}
