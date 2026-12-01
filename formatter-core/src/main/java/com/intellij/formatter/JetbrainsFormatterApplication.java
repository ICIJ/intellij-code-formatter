package com.intellij.formatter;

import com.intellij.formatter.config.CodeStyleLoader;
import com.intellij.formatter.core.DirectoryFormatter;
import com.intellij.formatter.core.FormatReport;
import com.intellij.formatter.core.JavaFileTraverser;
import org.jdom.JDOMException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import static com.intellij.formatter.bootstrap.FormatterBootstrap.initialize;

/**
 * Command-line application for formatting Java source files using IntelliJ IDEA's
 * formatting engine.
 *
 * <p>This application recursively formats (or checks) every matching {@code .java} file
 * under one or more directories, using IntelliJ's native formatting engine.</p>
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * java -jar formatter.jar [options] <directory>...
 *
 * Options:
 *   --style, -s <path>      Load IntelliJ code style from XML file (defaults to the
 *                           bundled ICIJ code style when omitted)
 *   --include, -i <pattern> File mask to include (repeatable, defaults to **\/*.java)
 *   --exclude, -e <pattern> File or directory mask to exclude (repeatable,
 *                           replaces default excludes when specified)
 *   --check                 Check formatting without writing changes
 *   --help, -h              Show this help message
 * }</pre>
 *
 * <h2>Examples</h2>
 * <pre>{@code
 * # Format every .java file under src/main/java
 * java -jar formatter.jar src/main/java
 *
 * # Format multiple directories in a single pass
 * java -jar formatter.jar src/main/java src/test/java
 *
 * # Format with custom code style
 * java -jar formatter.jar --style codestyle.xml src/main/java
 *
 * # Verify formatting without writing changes (for CI)
 * java -jar formatter.jar --check src/main/java
 *
 * # Filter files by glob pattern
 * java -jar formatter.jar --include "**\/*Service.java" --exclude "**\/generated/**" src/main/java
 * }</pre>
 *
 * @see DirectoryFormatter
 * @see CodeStyleLoader
 */
public final class JetbrainsFormatterApplication {
    private static final String VERSION = "2025.3.2";
    private static final int EXIT_SUCCESS = 0;
    private static final int EXIT_NOT_FORMATTED = 1;
    private static final int EXIT_ERROR = 2;

    private JetbrainsFormatterApplication() {
        // Application entry point - prevent instantiation
    }

    /**
     * Main entry point for the command-line formatter.
     *
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        if (args.length == 0) {
            printUsage();
            System.exit(EXIT_ERROR);
        }

        var directoryPaths = new ArrayList<String>();
        String stylePath = null;
        var checkOnly = false;
        var includes = new ArrayList<String>();
        var excludes = new ArrayList<String>();

        for (var i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--help", "-h" -> {
                    printHelp();
                    System.exit(EXIT_SUCCESS);
                }
                case "--version", "-v" -> {
                    System.out.println("idea-format " + VERSION);
                    System.exit(EXIT_SUCCESS);
                }
                case "--check" -> checkOnly = true;
                case "--style", "-s" -> {
                    if (i + 1 < args.length) {
                        stylePath = args[++i];
                    } else {
                        System.err.println("Error: " + args[i] + " requires a value");
                        printUsage();
                        System.exit(EXIT_ERROR);
                    }
                }
                case "--include", "-i" -> {
                    if (i + 1 < args.length) {
                        includes.add(args[++i]);
                    } else {
                        System.err.println("Error: " + args[i] + " requires a value");
                        printUsage();
                        System.exit(EXIT_ERROR);
                    }
                }
                case "--exclude", "-e" -> {
                    if (i + 1 < args.length) {
                        excludes.add(args[++i]);
                    } else {
                        System.err.println("Error: " + args[i] + " requires a value");
                        printUsage();
                        System.exit(EXIT_ERROR);
                    }
                }
                case "--lines" -> {
                    System.err.println("Error: --lines was removed; the CLI now formats/checks " +
                                       "whole directories. See CHANGELOG.md.");
                    System.exit(EXIT_ERROR);
                }
                default -> {
                    if (args[i].startsWith("-")) {
                        System.err.println("Error: Unknown option: " + args[i]);
                        printUsage();
                        System.exit(EXIT_ERROR);
                    } else {
                        directoryPaths.add(args[i]);
                    }
                }
            }
        }

        if (directoryPaths.isEmpty()) {
            System.err.println("Error: No directory specified");
            printUsage();
            System.exit(EXIT_ERROR);
        }

        var directories = new ArrayList<Path>();
        for (var dirPath : directoryPaths) {
            var dir = Path.of(dirPath);
            if (!Files.isDirectory(dir)) {
                System.err.println("Error: Not a directory: " + dirPath);
                System.exit(EXIT_ERROR);
            }
            directories.add(dir);
        }

        try {
            System.err.println("Initializing IntelliJ formatting engine...");
            initialize();
            System.err.println("Engine initialized");

            new CodeStyleLoader(stylePath).applyFromXml();
            System.err.println("Code style loaded successfully");

            System.err.println((checkOnly ? "Checking: " : "Formatting: ") + String.join(", ", directoryPaths));
            var effectiveIncludes = includes.isEmpty() ? JavaFileTraverser.DEFAULT_INCLUDES : includes;
            var effectiveExcludes = excludes.isEmpty() ? JavaFileTraverser.DEFAULT_EXCLUDES : excludes;
            var report = checkOnly
                    ? DirectoryFormatter.check(directories, effectiveIncludes, effectiveExcludes)
                    : DirectoryFormatter.format(directories, effectiveIncludes, effectiveExcludes);
            System.exit(printReportAndComputeExitCode(report, checkOnly));
        } catch (IOException | JDOMException | IllegalStateException e) {
            System.err.println("Error: " + e.getMessage());
            System.exit(EXIT_ERROR);
        } catch (Throwable t) {
            System.err.println("Error: unexpected failure");
            t.printStackTrace();
            System.exit(EXIT_ERROR);
        }
    }

    private static int printReportAndComputeExitCode(FormatReport report, boolean checkOnly) {
        if (checkOnly) {
            report.changed().forEach(System.out::println);
            if (report.changed().isEmpty()) {System.out.println("All files are formatted correctly!");} else {
                System.out.println(
                        report.changed().size() + " of " + report.totalFiles() + " files are not formatted correctly");
            }
        } else {
            report.changed().forEach(path -> System.out.println("Formatted: " + path));
            System.out.println("Formatted " + report.changed().size() + " of " + report.totalFiles() + " files");
        }

        report.failures().forEach((path, message) -> System.err.println("Failed: " + path + " - " + message));

        if (!report.failures().isEmpty()) {
            return EXIT_ERROR;
        }
        if (checkOnly && !report.changed().isEmpty()) {
            return EXIT_NOT_FORMATTED;
        }
        return EXIT_SUCCESS;
    }

    private static void printUsage() {
        System.err.println("Usage: idea-format [options] <directory>...");
        System.err.println("Try 'idea-format --help' for more information.");
    }

    private static void printHelp() {
        System.out.println("idea-format " + VERSION + " - IntelliJ IDEA Code Formatter");
        System.out.println();
        System.out.println(
                "Recursively formats .java files under one or more directories using IntelliJ IDEA's formatting engine.");
        System.out.println();
        System.out.println("USAGE:");
        System.out.println("    idea-format [OPTIONS] <directory>...");
        System.out.println();
        System.out.println("ARGUMENTS:");
        System.out.println("    <directory>...       One or more directories to search recursively for .java files");
        System.out.println();
        System.out.println("OPTIONS:");
        System.out.println("    -s, --style <path>      Load IntelliJ code style from XML file");
        System.out.println("                            (defaults to the bundled ICIJ code style when omitted)");
        System.out.println("    -i, --include <pattern> File mask to include (repeatable, defaults to **/*.java)");
        System.out.println("    -e, --exclude <pattern> File or directory mask to exclude (repeatable,");
        System.out.println("                            defaults to .git, build, target, out, node_modules)");
        System.out.println("    --check                 Check formatting without writing changes");
        System.out.println("    -h, --help              Show this help message");
        System.out.println("    -v, --version           Show version information");
        System.out.println();
        System.out.println("DEFAULT EXCLUDES (skipped at any depth unless overridden with -e/--exclude):");
        System.out.println("    **/.git/**, **/target/**, **/build/**, **/out/**, **/node_modules/**");
        System.out.println();
        System.out.println("EXAMPLES:");
        System.out.println("    idea-format src/main/java");
        System.out.println("    idea-format src/main/java src/test/java");
        System.out.println("    idea-format --check src/main/java");
        System.out.println("    idea-format --include \"**/*Service.java\" src/main/java");
        System.out.println("    idea-format --exclude \"**/generated/**\" src/main/java");
        System.out.println("    idea-format --style codestyle.xml src/main/java");
        System.out.println();
        System.out.println("EXIT CODES:");
        System.out.println("    0    Success (all formatted, or all already compliant)");
        System.out.println("    1    --check found files that are not formatted correctly");
        System.out.println("    2    Error (bad directory, or a file failed to read/format)");
        System.out.println();
        System.out.println("NOTES:");
        System.out.println("    - Requires Java 21 or later");
        System.out.println("    - First run may take 2-3 seconds for JVM warmup");
    }
}
