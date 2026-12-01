package com.akashic.mirrorprogress;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The plugin must load on every 1.7.10 hybrid, including KCauldron and Thermos, whose plugin remapper runs an old
 * ASM visitor. Found on a real KCauldron: it refuses any class with a MethodParameters attribute (javac 21 writes
 * one into every enum) and any call to a static method of an interface.
 */
class BytecodeCompatibilityTest {

    @Test
    void noAttributeTheOldRemapperRejects() throws IOException {
        Path classes = Paths.get("build/classes/java/main");
        List<String> offenders = new ArrayList<>();
        try (Stream<Path> files = Files.walk(classes)) {
            files.filter(p -> p.toString().endsWith(".class")).forEach(p -> {
                try {
                    String text = new String(Files.readAllBytes(p), StandardCharsets.ISO_8859_1);
                    if (text.contains("MethodParameters")) {
                        offenders.add(classes.relativize(p).toString());
                    }
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            });
        }
        assertTrue(offenders.isEmpty(), "MethodParameters (enums?) in: " + offenders);
    }

    @Test
    void noStaticMethodsOnInterfaces() throws IOException {
        Path sources = Paths.get("src/main/java");
        List<String> offenders = new ArrayList<>();
        try (Stream<Path> files = Files.walk(sources)) {
            files.filter(p -> p.toString().endsWith(".java")).forEach(p -> {
                try {
                    String text = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                    if (text.matches("(?s).*public interface \\w+.*") && text.matches("(?s).*\\n    static \\w.*")) {
                        offenders.add(p.getFileName().toString());
                    }
                    if (text.matches("(?s).*\\benum\\s+\\w+\\s*\\{.*")) {
                        offenders.add(p.getFileName().toString() + " (enum)");
                    }
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            });
        }
        assertTrue(offenders.isEmpty(), "static interface methods or enums in: " + offenders);
    }
}
