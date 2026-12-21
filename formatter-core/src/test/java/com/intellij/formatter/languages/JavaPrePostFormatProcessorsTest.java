package com.intellij.formatter.languages;

import com.intellij.formatter.config.CodeStyleLoader;
import com.intellij.formatter.core.StandaloneFormatter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression tests for Java {@code PreFormatProcessor} and {@code PostFormatProcessor} extensions (forced braces and
 * Javadoc wrapping/formatting).
 *
 * <p>These processors require PSI-to-Document synchronization to remain consistent across
 * pre-format, core format, and post-format passes.</p>
 */
@DisplayName("Java Pre/Post Format Processor Tests")
class JavaPrePostFormatProcessorsTest {
    private CodeStyleLoader loader;

    @BeforeEach
    void setUp() throws IOException {
        loader = new CodeStyleLoader(null);
    }

    @AfterEach
    void tearDown() {
        loader.resetToDefault();
    }

    @Test
    @DisplayName(
            "ICIJ style IF_BRACE_FORCE inserts braces on braceless if / else-if statements (keeping simple blocks on one line)")
    void icijStyleIfBraceForceInsertsBraces() throws Exception {
        loader.applyFromXml();

        var input = """
                public class Test {
                    int check(int x) {
                        if (x < 0) return -1;
                        else if (x == 0) return 0;
                        else return 1;
                    }
                }""";
        var expected = """
                public class Test {
                    int check(int x) {
                        if (x < 0) {return -1;} else if (x == 0) {return 0;} else {return 1;}
                    }
                }""";

        var actual = StandaloneFormatter.formatCode(input, "Test.java");
        assertEquals(expected, actual);
    }

    @Test
    @DisplayName("ICIJ style FOR/WHILE/DOWHILE_BRACE_FORCE insert braces on braceless loops")
    void icijStyleLoopBraceForceInsertsBraces() throws Exception {
        loader.applyFromXml();

        var input = """
                public class Test {
                    int loops(int n) {
                        int sum = 0;
                        for (int i = 0; i < n; i++) sum += i;
                        while (n > 0) n--;
                        do n++; while (n < 2);
                        return sum + n;
                    }
                }""";
        var expected = """
                public class Test {
                    int loops(int n) {
                        int sum = 0;
                        for (int i = 0; i < n; i++) {sum += i;}
                        while (n > 0) {n--;}
                        do {n++;} while (n < 2);
                        return sum + n;
                    }
                }""";

        var actual = StandaloneFormatter.formatCode(input, "Test.java");
        assertEquals(expected, actual);
    }

    @Test
    @DisplayName("Custom style with KEEP_SIMPLE_BLOCKS_IN_ONE_LINE=false expands forced braces to multiple lines")
    void customStyleExpandsForcedBracesToMultipleLines(@TempDir Path tempDir) throws Exception {
        var styleFile = tempDir.resolve("multiline-braces.xml");
        Files.writeString(styleFile, """
                <code_scheme name="MultilineBraces" version="173">
                  <codeStyleSettings language="JAVA">
                    <option name="KEEP_SIMPLE_BLOCKS_IN_ONE_LINE" value="false" />
                    <option name="IF_BRACE_FORCE" value="3" />
                    <option name="FOR_BRACE_FORCE" value="3" />
                    <option name="WHILE_BRACE_FORCE" value="3" />
                    <option name="DOWHILE_BRACE_FORCE" value="3" />
                  </codeStyleSettings>
                </code_scheme>
                """);
        loader = new CodeStyleLoader(styleFile.toString()).applyFromXml();

        var input = """
                import java.util.List;
                
                public class Test {
                    int compute(List<String> items, int n) {
                        if (items == null) return -1;
                        else if (items.isEmpty()) return 0;
                        int sum = 0;
                        for (int i = 0; i < n; i++) sum += i;
                        while (n > 0) n--;
                        do n++; while (n < 2);
                        return sum + n;
                    }
                }""";
        var expected = """
                import java.util.List;
                
                public class Test {
                    int compute(List<String> items, int n) {
                        if (items == null) {
                            return -1;
                        } else if (items.isEmpty()) {
                            return 0;
                        }
                        int sum = 0;
                        for (int i = 0; i < n; i++) {
                            sum += i;
                        }
                        while (n > 0) {
                            n--;
                        }
                        do {
                            n++;
                        } while (n < 2);
                        return sum + n;
                    }
                }""";

        var actual = StandaloneFormatter.formatCode(input, "Test.java");
        assertEquals(expected, actual);
    }

    @Test
    @DisplayName("WRAP_COMMENTS wraps long Javadoc lines to RIGHT_MARGIN")
    void wrapCommentsWrapsLongJavadoc() throws Exception {
        loader.applyFromXml();

        var input = """
                /**
                 * This Javadoc description intentionally exceeds the 120 character right margin configured in icij-codestyle.xml so that FormatCommentsProcessor must wrap it cleanly across lines.
                 */
                public class Test {
                    int x;
                }""";

        var actual = StandaloneFormatter.formatCode(input, "Test.java");
        for (var line : actual.split("\n")) {
            assertTrue(line.length() <= 120, "Expected line <= 120 chars, got (" + line.length() + "): " + line);
        }
        assertTrue(actual.contains("FormatCommentsProcessor"), "Javadoc text should be preserved");
    }

    @Test
    @DisplayName("Formatting with pre/post processors is idempotent across repeated passes")
    void formattingWithProcessorsIsIdempotent() throws Exception {
        loader.applyFromXml();

        var input = """
                import org.example.Foo;
                
                import java.util.List;
                
                /**
                 * Long javadoc line exceeding one hundred twenty characters to exercise both pre-format comment wrapping and post-format brace insertion together.
                 */
                public class Test {
                    int compute(List<Foo> items) {
                        if (items == null) return 0;
                        return items.size();
                    }
                }""";

        var first = StandaloneFormatter.formatCode(input, "Test.java");
        var second = StandaloneFormatter.formatCode(first, "Test.java");
        assertEquals(first, second);
        assertTrue(first.contains("{return 0;}") || first.contains("{\n"));
    }
}
