package org.icij.formatter.maven;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies the shaded {@code formatter-core} uber-jar in an isolated JVM (without unshaded IDE
 * jars on the classpath) across all supported languages and modern Java 21 constructs.
 *
 * <p>Unit tests in {@code formatter-core} run against unshaded IDE dependencies and therefore
 * cannot detect classes accidentally dropped by {@code maven-shade-plugin} excludes; this test
 * catches missing classes directly against the packaged jar.</p>
 */
class ShadedJarLanguagesTest {

    @Test
    void shadedJarFormatsAllSupportedLanguagesAndJava21Constructs(@TempDir Path tempDir) throws Exception {
        var coreJar = new File(System.getProperty("formatterCoreJar"));
        assumeTrue(coreJar.isFile(),
                "formatter-core jar not built yet; run `./mvnw package` from the repo root first: " + coreJar);

        var runner = tempDir.resolve("ShadedSmokeRunner.java");
        Files.writeString(runner, """
                import com.intellij.formatter.config.CodeStyleLoader;
                import com.intellij.formatter.core.StandaloneFormatter;

                public class ShadedSmokeRunner {
                    public static void main(String[] args) throws Exception {
                        new CodeStyleLoader(null).applyFromXml();

                        check("Java21.java",
                                \"\"\"
                                package com.example;
                                import java.util.List;
                                /**
                                 * Summary javadoc.
                                 * @param id identifier
                                 */
                                public sealed interface Shape permits Circle,Rect{
                                enum Kind{SMALL,LARGE;public String label(){return name().toLowerCase();}}
                                default String describe(Object o){return switch(o){case String s when s.length()>3->"long:"+s;case Integer i->"int:"+i;default->"other";};}
                                }
                                record Circle(double r)implements Shape{}
                                record Rect(double w,double h)implements Shape{}
                                \"\"\",
                                "public sealed interface Shape permits Circle, Rect {");

                        check("module-info.java",
                                "module com.example.demo{requires java.logging;exports com.example.api;}",
                                "module com.example.demo {");

                        String rangeOut = StandaloneFormatter.formatCodeRange(
                                "public class R{\\nvoid a(){int x=1;}\\nvoid b(){int y=2;}\\n}",
                                "R.java", 3, 3);
                        if (!rangeOut.contains("void a(){int x=1;}") || !rangeOut.contains("void b() {")) {
                            throw new AssertionError("Unexpected range output:\\n" + rangeOut);
                        }

                        check("Sample.kt",
                                "data class User(val name:String,val age:Int){fun greet():String{return when(age){in 0..17->\\"hi\\";else->\\"hello\\"}}}",
                                "data class User(val name: String, val age: Int)");

                        check("Sample.groovy",
                                "class Demo{def run(list){list.collect{it*2}}}",
                                "class Demo {");

                        check("sample.xml",
                                "<root><child a=\\"1\\">text</child></root>",
                                "    <child a=\\"1\\">text</child>");

                        check("sample.html",
                                "<!DOCTYPE html><html><body><div><p>hi</p></div></body></html>",
                                "<body>");

                        check("sample.json",
                                "{\\"a\\":1,\\"b\\":[1,2,3],\\"c\\":{\\"d\\":true}}",
                                "\\"a\\": 1");

                        check("sample.yaml",
                                "root:\\n  items:\\n    - one\\n    - two\\n",
                                "root:");

                        check("sample.properties",
                                "key1=value1\\nkey2 = value2\\n",
                                "key1");

                        System.out.println("ALL_SHADED_CHECKS_OK");
                    }

                    private static void check(String fileName, String input, String expectedSnippet) throws Exception {
                        String formatted = StandaloneFormatter.formatCode(input, fileName);
                        if (!formatted.contains(expectedSnippet)) {
                            throw new AssertionError(fileName + " missing snippet [" + expectedSnippet
                                    + "], got:\\n" + formatted);
                        }
                        String secondPass = StandaloneFormatter.formatCode(formatted, fileName);
                        if (!formatted.equals(secondPass)) {
                            throw new AssertionError(fileName + " formatting was not idempotent");
                        }
                    }
                }
                """);

        var javaExecutable = System.getProperty("java.home") + File.separator + "bin" + File.separator + "java";
        var command = List.of(
                javaExecutable,
                "-Djava.awt.headless=true",
                "--add-opens", "java.base/java.lang=ALL-UNNAMED",
                "--add-opens", "java.base/java.lang.reflect=ALL-UNNAMED",
                "--add-opens", "java.base/java.io=ALL-UNNAMED",
                "--add-opens", "java.base/java.util=ALL-UNNAMED",
                "--add-opens", "java.base/java.util.concurrent=ALL-UNNAMED",
                "--add-opens", "java.desktop/sun.awt=ALL-UNNAMED",
                "--add-opens", "java.desktop/java.awt=ALL-UNNAMED",
                "--add-opens", "java.desktop/javax.swing=ALL-UNNAMED",
                "-cp", coreJar.getAbsolutePath(),
                runner.toAbsolutePath().toString()
        );

        var process = new ProcessBuilder(command).redirectErrorStream(true).start();
        var output = new String(process.getInputStream().readAllBytes());
        var exitCode = process.waitFor();
        assertEquals(0, exitCode, "Shaded jar smoke test failed:\n" + output);
        assertTrue(output.contains("ALL_SHADED_CHECKS_OK"), "Missing success marker:\n" + output);
    }

    @Test
    void shadedJarHasNoDanglingServiceProviders() throws Exception {
        var coreJar = new File(System.getProperty("formatterCoreJar"));
        assumeTrue(coreJar.isFile(),
                "formatter-core jar not built yet; run `./mvnw package` from the repo root first: " + coreJar);

        var dangling = new ArrayList<String>();
        try (var jar = new JarFile(coreJar)) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                var name = entry.getName();
                if (!name.startsWith("META-INF/services/") || entry.isDirectory()) {
                    continue;
                }
                var content = new String(jar.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
                for (var rawLine : content.split("\\R")) {
                    var idx = rawLine.indexOf('#');
                    var provider = (idx >= 0 ? rawLine.substring(0, idx) : rawLine).trim();
                    if (provider.isEmpty()) {
                        continue;
                    }
                    var classPath = provider.replace('.', '/') + ".class";
                    if (jar.getEntry(classPath) == null) {
                        dangling.add(name + " -> " + provider);
                    }
                }
            }
        }
        assertTrue(dangling.isEmpty(), "Dangling META-INF/services entries in shaded jar:\n" + String.join("\n", dangling));
    }
}
