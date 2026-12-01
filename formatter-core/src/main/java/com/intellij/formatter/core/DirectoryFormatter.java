package com.intellij.formatter.core;

import com.intellij.formatter.bootstrap.BootstrapLogger;
import lombok.experimental.UtilityClass;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Runs every {@code .java} file under one or more directories through {@link StandaloneFormatter},
 * either writing changes back ({@link #format}) or only reporting them ({@link #check}).
 */
@UtilityClass
public class DirectoryFormatter {
    private static final String COMPONENT = "DirectoryFormatter";

    /**
     * Reformats every matching {@code .java} file found under {@code directory} in place,
     * writing back only files whose content actually changed.
     */
    public static FormatReport format(Path directory) throws IOException {
        return format(List.of(directory), null, null);
    }

    /**
     * Checks every matching {@code .java} file found under {@code directory} against its
     * formatted form, without writing any changes.
     */
    public static FormatReport check(Path directory) throws IOException {
        return check(List.of(directory), null, null);
    }

    /**
     * Reformats every matching {@code .java} file found under {@code directory} with custom
     * include/exclude patterns in place.
     */
    public static FormatReport format(Path directory, List<String> includes, List<String> excludes) throws IOException {
        return format(List.of(directory), includes, excludes);
    }

    /**
     * Checks every matching {@code .java} file found under {@code directory} with custom
     * include/exclude patterns without writing changes.
     */
    public static FormatReport check(Path directory, List<String> includes, List<String> excludes) throws IOException {
        return check(List.of(directory), includes, excludes);
    }

    /**
     * Reformats every matching {@code .java} file found across {@code directories} in place.
     */
    public static FormatReport format(List<Path> directories, List<String> includes, List<String> excludes) throws IOException {
        return run(directories, includes, excludes, true);
    }

    /**
     * Checks every matching {@code .java} file found across {@code directories} against its
     * formatted form, without writing any changes.
     */
    public static FormatReport check(List<Path> directories, List<String> includes, List<String> excludes) throws IOException {
        return run(directories, includes, excludes, false);
    }

    private static FormatReport run(List<Path> directories, List<String> includes, List<String> excludes, boolean write) throws IOException {
        var files = new ArrayList<Path>();
        var seen = new HashSet<Path>();
        for (var directory : directories) {
            if (!Files.isDirectory(directory)) {
                BootstrapLogger.warn(COMPONENT, "Directory does not exist or is not a directory: " + directory);
                continue;
            }
            for (var file : JavaFileTraverser.findJavaFiles(directory, includes, excludes)) {
                if (seen.add(file)) {
                    files.add(file);
                }
            }
        }
        var changed = new ArrayList<Path>();
        var failures = new LinkedHashMap<Path, String>();

        for (var file : files) {
            try {
                var original = Files.readString(file);
                var formatted = StandaloneFormatter.formatCode(original, file.getFileName().toString());
                if (!formatted.equals(original)) {
                    changed.add(file);
                    if (write) {
                        Files.writeString(file, formatted);
                    }
                }
            } catch (FormattingException e) {
                BootstrapLogger.debug(COMPONENT, "Formatting failed for " + file, e);
                failures.put(file, e.getMessage());
            } catch (IOException e) {
                BootstrapLogger.debug(COMPONENT, "I/O error reading/writing " + file, e);
                failures.put(file, "I/O error: " + e.getMessage());
            }
        }

        return new FormatReport(files.size(), changed, failures);
    }
}
