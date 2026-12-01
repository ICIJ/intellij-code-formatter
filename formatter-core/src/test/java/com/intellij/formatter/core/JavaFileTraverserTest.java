package com.intellij.formatter.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("JavaFileTraverser Tests")
class JavaFileTraverserTest {
    @Test
    @DisplayName("finds .java files nested in subdirectories")
    void findsNestedJavaFiles(@TempDir Path tempDir) throws IOException {
        var top = tempDir.resolve("Top.java");
        Files.writeString(top, "class Top {}");

        var nestedDir = tempDir.resolve("a/b");
        Files.createDirectories(nestedDir);
        var nested = nestedDir.resolve("Nested.java");
        Files.writeString(nested, "class Nested {}");

        var found = JavaFileTraverser.findJavaFiles(tempDir);

        assertEquals(2, found.size());
        assertEquals(Set.of(top, nested), new HashSet<>(found));
    }

    @Test
    @DisplayName("ignores non-.java files")
    void ignoresNonJavaFiles(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("Keep.java"), "class Keep {}");
        Files.writeString(tempDir.resolve("Ignore.txt"), "not java");

        var found = JavaFileTraverser.findJavaFiles(tempDir);

        assertEquals(List.of(tempDir.resolve("Keep.java")), found);
    }

    @Test
    @DisplayName("skips excluded directories at the top level")
    void skipsExcludedDirectoriesAtTopLevel(@TempDir Path tempDir) throws IOException {
        var buildDir = tempDir.resolve("build");
        Files.createDirectories(buildDir);
        Files.writeString(buildDir.resolve("Generated.java"), "class Generated {}");
        Files.writeString(tempDir.resolve("Real.java"), "class Real {}");

        var found = JavaFileTraverser.findJavaFiles(tempDir);

        assertEquals(List.of(tempDir.resolve("Real.java")), found);
    }

    @Test
    @DisplayName("skips excluded directories nested at any depth")
    void skipsExcludedDirectoriesAtAnyDepth(@TempDir Path tempDir) throws IOException {
        var nestedTarget = tempDir.resolve("src/main/target");
        Files.createDirectories(nestedTarget);
        Files.writeString(nestedTarget.resolve("Generated.java"), "class Generated {}");
        var real = tempDir.resolve("src/main/Real.java");
        Files.writeString(real, "class Real {}");

        var found = JavaFileTraverser.findJavaFiles(tempDir);

        assertEquals(List.of(real), found);
    }

    @Test
    @DisplayName("returns an empty list for an empty directory")
    void returnsEmptyListForEmptyDirectory(@TempDir Path tempDir) throws IOException {
        assertTrue(JavaFileTraverser.findJavaFiles(tempDir).isEmpty());
    }

    @Test
    @DisplayName("returns files in sorted order")
    void returnsFilesInSortedOrder(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("Zebra.java"), "class Zebra {}");
        Files.writeString(tempDir.resolve("Apple.java"), "class Apple {}");

        var found = JavaFileTraverser.findJavaFiles(tempDir);

        assertEquals(List.of(tempDir.resolve("Apple.java"), tempDir.resolve("Zebra.java")), found);
    }

    @Test
    @DisplayName("exposes transparent default includes and excludes constants")
    void exposesDefaultConstants() {
        assertEquals(List.of("**/*.java"), JavaFileTraverser.DEFAULT_INCLUDES);
        assertEquals(List.of(
                "**/.git/**",
                "**/target/**",
                "**/build/**",
                "**/out/**",
                "**/node_modules/**"
        ), JavaFileTraverser.DEFAULT_EXCLUDES);
    }

    @Test
    @DisplayName("skips all default excluded directories when excludes parameter is null")
    void skipsAllDefaultExcludedDirectoriesWithNullExcludes(@TempDir Path tempDir) throws IOException {
        for (var dirName : List.of(".git", "build", "target", "out", "node_modules")) {
            var dir = tempDir.resolve(dirName);
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("Generated.java"), "class Generated {}");
        }
        var keep = tempDir.resolve("Keep.java");
        Files.writeString(keep, "class Keep {}");

        var found = JavaFileTraverser.findJavaFiles(tempDir, null, null);

        assertEquals(List.of(keep), found);
    }

    @Test
    @DisplayName("custom excludes override defaults completely without hidden magic")
    void customExcludesOverrideDefaultsWithoutHiddenMagic(@TempDir Path tempDir) throws IOException {
        var buildDir = tempDir.resolve("build");
        Files.createDirectories(buildDir);
        var buildFile = buildDir.resolve("BuildGenerated.java");
        Files.writeString(buildFile, "class BuildGenerated {}");

        var gitDir = tempDir.resolve(".git");
        Files.createDirectories(gitDir);
        Files.writeString(gitDir.resolve("GitGenerated.java"), "class GitGenerated {}");

        // Custom excludes only excludes .git, so build/ is NOT excluded
        var found = JavaFileTraverser.findJavaFiles(tempDir, null, List.of("**/.git/**"));

        assertEquals(List.of(buildFile), found);
    }

    @Test
    @DisplayName("explicitly empty excludes disables all exclusions completely")
    void emptyExcludesDisablesAllExclusions(@TempDir Path tempDir) throws IOException {
        var buildDir = tempDir.resolve("build");
        Files.createDirectories(buildDir);
        var buildFile = buildDir.resolve("Build.java");
        Files.writeString(buildFile, "class Build {}");

        var targetDir = tempDir.resolve("target");
        Files.createDirectories(targetDir);
        var targetFile = targetDir.resolve("Target.java");
        Files.writeString(targetFile, "class Target {}");

        var found = JavaFileTraverser.findJavaFiles(tempDir, List.of(), List.of());

        assertEquals(List.of(buildFile, targetFile), found);
    }

    @Test
    @DisplayName("filters files matching include glob patterns")
    void filtersByIncludePatterns(@TempDir Path tempDir) throws IOException {
        var service1 = tempDir.resolve("UserService.java");
        var service2 = tempDir.resolve("sub/OrderService.java");
        var model = tempDir.resolve("UserModel.java");
        Files.createDirectories(service2.getParent());
        Files.writeString(service1, "class UserService {}");
        Files.writeString(service2, "class OrderService {}");
        Files.writeString(model, "class UserModel {}");

        var found = JavaFileTraverser.findJavaFiles(tempDir, List.of("**/*Service.java"), null);

        assertEquals(List.of(service1, service2), found);
    }

    @Test
    @DisplayName("filters files matching exclude glob patterns")
    void filtersByExcludePatterns(@TempDir Path tempDir) throws IOException {
        var normal = tempDir.resolve("Service.java");
        var dto = tempDir.resolve("UserDto.java");
        Files.writeString(normal, "class Service {}");
        Files.writeString(dto, "class UserDto {}");

        var found = JavaFileTraverser.findJavaFiles(tempDir, null, List.of("**/*Dto.java"));

        assertEquals(List.of(normal), found);
    }

    @Test
    @DisplayName("prunes directory subtrees matching directory exclude pattern")
    void prunesDirectorySubtree(@TempDir Path tempDir) throws IOException {
        var generatedDir = tempDir.resolve("src/main/generated/deep");
        Files.createDirectories(generatedDir);
        Files.writeString(generatedDir.resolve("Gen1.java"), "class Gen1 {}");
        Files.writeString(generatedDir.resolve("Gen2.java"), "class Gen2 {}");

        var mainFile = tempDir.resolve("src/main/Main.java");
        Files.writeString(mainFile, "class Main {}");

        var found = JavaFileTraverser.findJavaFiles(tempDir, null, List.of("**/generated/**"));

        assertEquals(List.of(mainFile), found);
    }

    @Test
    @DisplayName("exclude takes precedence over include when file matches both")
    void excludeTakesPrecedenceOverInclude(@TempDir Path tempDir) throws IOException {
        var normalService = tempDir.resolve("GoodService.java");
        var excludedService = tempDir.resolve("GeneratedService.java");
        Files.writeString(normalService, "class GoodService {}");
        Files.writeString(excludedService, "class GeneratedService {}");

        var found = JavaFileTraverser.findJavaFiles(
                tempDir,
                List.of("**/*Service.java"),
                List.of("**/*Generated*.java")
        );

        assertEquals(List.of(normalService), found);
    }
}
