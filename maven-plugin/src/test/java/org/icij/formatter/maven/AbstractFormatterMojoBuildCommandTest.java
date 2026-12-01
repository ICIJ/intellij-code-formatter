package org.icij.formatter.maven;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AbstractFormatterMojoBuildCommandTest {

    private final File coreJar = new File("/tmp/intellij-code-formatter.jar");
    private final File codeStyle = new File("/tmp/icij-codestyle.xml");
    private final File directory = new File("/tmp/src/main/java");

    @Test
    void checkMode_includesCheckFlagAndAllAddOpensFlags() {
        var command = AbstractFormatterMojo.buildCommand("/usr/bin/java", coreJar, codeStyle, true, directory);

        assertEquals("/usr/bin/java", command.get(0));
        assertTrue(command.containsAll(AbstractFormatterMojo.ADD_OPENS_FLAGS));
        assertTrue(command.contains("-jar"));
        assertEquals(coreJar.getAbsolutePath(), command.get(command.indexOf("-jar") + 1));
        assertTrue(command.contains("--style"));
        assertEquals(codeStyle.getAbsolutePath(), command.get(command.indexOf("--style") + 1));
        assertTrue(command.contains("--check"));
        assertEquals(directory.getAbsolutePath(), command.get(command.size() - 1));
    }

    @Test
    void formatMode_omitsCheckFlag() {
        var command = AbstractFormatterMojo.buildCommand("/usr/bin/java", coreJar, codeStyle, false, directory);

        assertFalse(command.contains("--check"));
        assertEquals(directory.getAbsolutePath(), command.get(command.size() - 1));
    }

    @Test
    void noCodeStyleOverride_omitsStyleFlag_soTheForkedFormatterUsesItsBundledDefault() {
        var command = AbstractFormatterMojo.buildCommand("/usr/bin/java", coreJar, null, false, directory);

        assertFalse(command.contains("--style"));
    }

    @Test
    void includesAndExcludes_appendedToCommand() {
        var includes = List.of("**/*Service.java", "**/*Controller.java");
        var excludes = List.of("**/generated/**", "**/*Dto.java");

        var command = AbstractFormatterMojo.buildCommand(
                "/usr/bin/java", coreJar, codeStyle, false, List.of(directory), includes, excludes);

        assertTrue(command.contains("--include"));
        assertTrue(command.contains("--exclude"));

        int inc1 = command.indexOf("--include");
        assertEquals("**/*Service.java", command.get(inc1 + 1));
        int inc2 = inc1 + 2 + command.subList(inc1 + 2, command.size()).indexOf("--include");
        assertEquals("**/*Controller.java", command.get(inc2 + 1));

        int exc1 = command.indexOf("--exclude");
        assertEquals("**/generated/**", command.get(exc1 + 1));
        int exc2 = exc1 + 2 + command.subList(exc1 + 2, command.size()).indexOf("--exclude");
        assertEquals("**/*Dto.java", command.get(exc2 + 1));

        assertEquals(directory.getAbsolutePath(), command.get(command.size() - 1));
    }

    @Test
    void multipleDirectories_appendedToCommand() {
        var dir1 = new File("/tmp/src/main/java");
        var dir2 = new File("/tmp/src/test/java");

        var command = AbstractFormatterMojo.buildCommand(
                "/usr/bin/java", coreJar, null, true, List.of(dir1, dir2), null, null);

        assertEquals(dir1.getAbsolutePath(), command.get(command.size() - 2));
        assertEquals(dir2.getAbsolutePath(), command.get(command.size() - 1));
        assertFalse(command.contains("--include"));
        assertFalse(command.contains("--exclude"));
    }

    @Test
    void emptyOrNullIncludesAndExcludes_omitsFlags() {
        var command = AbstractFormatterMojo.buildCommand(
                "/usr/bin/java", coreJar, null, false, List.of(directory), List.of(), List.of());

        assertFalse(command.contains("--include"));
        assertFalse(command.contains("--exclude"));
    }
}
