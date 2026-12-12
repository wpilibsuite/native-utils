package org.wpilib.nativeutils.dependencies;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import javax.inject.Inject;

import org.gradle.api.Project;
import org.gradle.api.file.FileCollection;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.nativeplatform.BuildType;
import org.gradle.nativeplatform.platform.NativePlatform;

public abstract class WPISharedMavenDependency extends WPIMavenDependency {
    public static final List<String> SHARED_MATCHERS = List.of("**/*.so", "**/*.so.*", "**/*.dylib", "**/*.lib");
    public static final List<String> RUNTIME_MATCHERS = List.of("**/*.so", "**/*.so.*", "**/*.dylib", "**/*.dll", "**/*.pdb");
    public static final List<String> SHARED_EXCLUDES = List.of("**/*.so.debug", "**/*.so.*.debug", "**/*jni*", "**/*java*");
    public static final List<String> RUNTIME_EXCLUDES = List.of();

    @Inject
    public WPISharedMavenDependency(String name, Project project) {
        super(name, project);
    }

    @Override
    public Optional<ResolvedNativeDependency> resolveNativeDependency(NativePlatform platform, BuildType buildType, Optional<FastDownloadDependencySet> loaderDependencySet) {
        Optional<ResolvedNativeDependency> resolvedDep = tryFromCache(platform, buildType);
        if (resolvedDep.isPresent()) {
            return resolvedDep;
        }

        Set<String> targetPlatforms = getTargetPlatforms().get();
        String platformName = platform.getName();
        if (!targetPlatforms.contains(platformName)) {
            return null;
        }

        String buildTypeName = buildType.getName();
        if (getNoDebugSplit().getOrElse(false)) {
            buildTypeName = "release";
        }

        FileCollection headers = getArtifactRoots(getHeaderClassifier().getOrElse(null), ArtifactType.HEADERS, loaderDependencySet);
        FileCollection sources = getArtifactRoots(getSourceClassifier().getOrElse(null), ArtifactType.SOURCES, loaderDependencySet);

        List<String> sharedExcludes = SHARED_EXCLUDES;
        Set<String> extraExcludes = getExtraSharedExcludes().get();
        if (!extraExcludes.isEmpty()) {
            sharedExcludes = new ArrayList<>(sharedExcludes);
            sharedExcludes.addAll(extraExcludes);
        }

        String classifier = platformName + getSharedClassifierSuffix().getOrElse("");
        FileCollection linkFiles = getArtifactFiles(classifier, buildTypeName, SHARED_MATCHERS, sharedExcludes, ArtifactType.LINK, loaderDependencySet);

        FileCollection runtimeFiles;
        Set<String> skipAtRuntimePlatforms = getSkipAtRuntimePlatforms().getOrNull();
        if (skipAtRuntimePlatforms != null && skipAtRuntimePlatforms.contains(platformName)) {
            runtimeFiles = getProject().files();
        } else {
            runtimeFiles = getArtifactFiles(classifier, buildTypeName, RUNTIME_MATCHERS, RUNTIME_EXCLUDES, ArtifactType.RUNTIME, loaderDependencySet);
        }

        resolvedDep = Optional.of(new ResolvedNativeDependency(headers, sources, linkFiles, runtimeFiles));

        addToCache(platform, buildType, resolvedDep);
        return resolvedDep;
    }

    public abstract SetProperty<String> getSkipAtRuntimePlatforms();

    /** Optional classifier suffix between the platform and build type, e.g. "shared". */
    public abstract Property<String> getSharedClassifierSuffix();

    public abstract Property<Boolean> getNoDebugSplit();
}
