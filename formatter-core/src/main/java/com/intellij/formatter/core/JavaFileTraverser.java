package com.intellij.formatter.core;

import lombok.experimental.UtilityClass;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Recursively finds {@code .java} files under a directory, supporting include/exclude
 * glob patterns and directory subtree pruning.
 */
@UtilityClass
public class JavaFileTraverser {
    public static final List<String> DEFAULT_INCLUDES = List.of("**/*.java");
    public static final List<String> DEFAULT_EXCLUDES = List.of(
            "**/.git/**",
            "**/target/**",
            "**/build/**",
            "**/out/**",
            "**/node_modules/**"
    );

    /**
     * Finds all {@code .java} files under {@code root} using default include and exclude patterns.
     *
     * @param root the directory to search
     * @return matching files in sorted order
     * @throws IOException if the directory tree cannot be walked
     */
    public static List<Path> findJavaFiles(Path root) throws IOException {
        return findJavaFiles(root, DEFAULT_INCLUDES, DEFAULT_EXCLUDES);
    }

    /**
     * Finds all {@code .java} files under {@code root} matching the specified include and
     * exclude glob patterns. Exclude patterns take precedence over includes.
     *
     * @param root     the directory to search
     * @param includes include glob patterns; if null or empty, defaults to {@link #DEFAULT_INCLUDES}
     * @param excludes exclude glob patterns; if null, defaults to {@link #DEFAULT_EXCLUDES};
     *                 if explicitly empty, no exclusions are applied
     * @return matching files in sorted order
     * @throws IOException if the directory tree cannot be walked
     */
    public static List<Path> findJavaFiles(Path root, List<String> includes, List<String> excludes) throws IOException {
        var effectiveIncludes = (includes == null || includes.isEmpty()) ? DEFAULT_INCLUDES : includes;
        var effectiveExcludes = (excludes == null) ? DEFAULT_EXCLUDES : excludes;

        var includeMatcher = new PathPatternMatcher(effectiveIncludes);
        var excludeMatcher = new PathPatternMatcher(effectiveExcludes);

        var results = new ArrayList<Path>();

        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (dir.equals(root)) {
                    return FileVisitResult.CONTINUE;
                }
                var rel = root.relativize(dir);
                if (excludeMatcher.matchesDirectory(rel)) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (file.getFileName().toString().endsWith(".java")) {
                    var rel = root.relativize(file);
                    if (includeMatcher.matchesPath(rel) && !excludeMatcher.matchesPath(rel)) {
                        results.add(file);
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });

        Collections.sort(results);
        return results;
    }

    private static class PathPatternMatcher {
        private final List<PathMatcher> pathMatchers;
        private final List<PathMatcher> dirMatchers;

        PathPatternMatcher(List<String> patterns) {
            var fs = FileSystems.getDefault();
            this.pathMatchers = new ArrayList<>();
            this.dirMatchers = new ArrayList<>();

            for (var raw : patterns) {
                var p = raw.replace('\\', '/');
                while (p.startsWith("/")) {
                    p = p.substring(1);
                }
                if (p.endsWith("/")) {
                    p = p + "**";
                }

                this.pathMatchers.add(fs.getPathMatcher("glob:" + p));
                if (p.startsWith("**/")) {
                    this.pathMatchers.add(fs.getPathMatcher("glob:" + p.substring(3)));
                }

                if (p.endsWith("/**")) {
                    var base = p.substring(0, p.length() - 3);
                    this.dirMatchers.add(fs.getPathMatcher("glob:" + base));
                    if (base.startsWith("**/")) {
                        this.dirMatchers.add(fs.getPathMatcher("glob:" + base.substring(3)));
                    }
                } else {
                    this.dirMatchers.add(fs.getPathMatcher("glob:" + p));
                    if (p.startsWith("**/")) {
                        this.dirMatchers.add(fs.getPathMatcher("glob:" + p.substring(3)));
                    }
                }
            }
        }

        boolean matchesPath(Path path) {
            for (var m : pathMatchers) {
                if (m.matches(path)) {
                    return true;
                }
            }
            return false;
        }

        boolean matchesDirectory(Path dir) {
            for (var m : dirMatchers) {
                if (m.matches(dir)) {
                    return true;
                }
            }
            return false;
        }
    }
}
