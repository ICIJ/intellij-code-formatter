import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

/**
 * Repacks a shaded uber-jar by copying unmodified {@code .class} entries that survived
 * ProGuard reachability analysis (plus their transitive superclass, interface, and
 * enclosing-class closure) together with all non-class resources and multi-release entries.
 *
 * <p>Avoids ProGuard bytecode rewriting and preverification issues against partial IDE jars
 * while still pruning unreachable classes cleanly.</p>
 */
public final class RepackShrunkJar {

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("Usage: RepackShrunkJar <shaded-jar> <proguard-probe-jar>");
            System.exit(2);
        }
        Path shadedJar = Path.of(args[0]);
        Path probeJar = Path.of(args[1]);
        Path repackedJar = shadedJar.resolveSibling(shadedJar.getFileName() + ".repacked");

        Set<String> kept = new HashSet<>();
        try (JarFile probe = new JarFile(probeJar.toFile())) {
            Enumeration<JarEntry> entries = probe.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.endsWith(".class")) {
                    kept.add(name);
                }
            }
        }

        int keptEntries = 0;
        int prunedEntries = 0;
        int addedHierarchy = 0;

        try (JarFile source = new JarFile(shadedJar.toFile())) {
            Set<String> allEntries = new HashSet<>();
            Enumeration<JarEntry> scan = source.entries();
            while (scan.hasMoreElements()) {
                allEntries.add(scan.nextElement().getName());
            }

            ArrayDeque<String> queue = new ArrayDeque<>(kept);
            while (!queue.isEmpty()) {
                String cls = queue.removeFirst();
                JarEntry entry = source.getJarEntry(cls);
                if (entry == null) {
                    continue;
                }
                int dollar = cls.lastIndexOf('$');
                if (dollar > 0) {
                    String outer = cls.substring(0, dollar) + ".class";
                    if (allEntries.contains(outer) && kept.add(outer)) {
                        queue.addLast(outer);
                        addedHierarchy++;
                    }
                }
                byte[] bytes = source.getInputStream(entry).readAllBytes();
                for (String dep : parseSuperAndInterfaces(bytes)) {
                    if (allEntries.contains(dep) && kept.add(dep)) {
                        queue.addLast(dep);
                        addedHierarchy++;
                    }
                }
            }

            try (JarOutputStream out = new JarOutputStream(
                    new BufferedOutputStream(Files.newOutputStream(repackedJar)))) {
                Enumeration<JarEntry> entries = source.entries();
                while (entries.hasMoreElements()) {
                    JarEntry inEntry = entries.nextElement();
                    String name = inEntry.getName();
                    if (name.endsWith(".class") && !name.startsWith("META-INF/versions/")) {
                        if (!kept.contains(name)) {
                            prunedEntries++;
                            continue;
                        }
                    }
                    JarEntry outEntry = new JarEntry(name);
                    if (inEntry.getTime() >= 0) {
                        outEntry.setTime(inEntry.getTime());
                    }
                    out.putNextEntry(outEntry);
                    if (!inEntry.isDirectory()) {
                        try (BufferedInputStream in = new BufferedInputStream(source.getInputStream(inEntry))) {
                            in.transferTo(out);
                        }
                    }
                    out.closeEntry();
                    keptEntries++;
                }
            }
        }

        long beforeBytes = Files.size(shadedJar);
        long afterBytes = Files.size(repackedJar);
        Files.move(repackedJar, shadedJar, StandardCopyOption.REPLACE_EXISTING);
        Files.deleteIfExists(probeJar);

        System.out.printf(
                "RepackShrunkJar: %.1f MiB -> %.1f MiB (kept=%d, pruned=%d, hierarchyClosure=+%d)%n",
                beforeBytes / (1024.0 * 1024.0),
                afterBytes / (1024.0 * 1024.0),
                keptEntries,
                prunedEntries,
                addedHierarchy);
    }

    private static Set<String> parseSuperAndInterfaces(byte[] data) throws IOException {
        Set<String> deps = new HashSet<>();
        if (data.length < 10) {
            return deps;
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
            int magic = in.readInt();
            if (magic != 0xCAFEBABE) {
                return deps;
            }
            in.readUnsignedShort(); // minor
            in.readUnsignedShort(); // major
            int cpCount = in.readUnsignedShort();

            Map<Integer, String> utf8 = new HashMap<>();
            Map<Integer, Integer> classIdx = new HashMap<>();

            for (int i = 1; i < cpCount; i++) {
                int tag = in.readUnsignedByte();
                switch (tag) {
                    case 1 -> { // CONSTANT_Utf8
                        int len = in.readUnsignedShort();
                        byte[] buf = in.readNBytes(len);
                        utf8.put(i, new String(buf, StandardCharsets.UTF_8));
                    }
                    case 3, 4 -> in.skipBytes(4); // Integer, Float
                    case 5, 6 -> { // Long, Double (occupy two slots)
                        in.skipBytes(8);
                        i++;
                    }
                    case 7 -> classIdx.put(i, in.readUnsignedShort()); // CONSTANT_Class
                    case 8, 16, 19, 20 -> in.skipBytes(2); // String, MethodType, Module, Package
                    case 9, 10, 11, 12, 17, 18 -> in.skipBytes(4); // Fieldref, Methodref, InterfaceMethodref, NameAndType, Dynamic, InvokeDynamic
                    case 15 -> in.skipBytes(3); // MethodHandle
                    default -> {
                        return deps;
                    }
                }
            }

            in.readUnsignedShort(); // access_flags
            in.readUnsignedShort(); // this_class
            int superClass = in.readUnsignedShort();
            int ifaceCount = in.readUnsignedShort();

            addClassDep(deps, superClass, classIdx, utf8);
            for (int i = 0; i < ifaceCount; i++) {
                addClassDep(deps, in.readUnsignedShort(), classIdx, utf8);
            }
        }
        return deps;
    }

    private static void addClassDep(Set<String> deps, int index, Map<Integer, Integer> classIdx,
                                    Map<Integer, String> utf8) {
        Integer nameIdx = classIdx.get(index);
        if (nameIdx == null) {
            return;
        }
        String internalName = utf8.get(nameIdx);
        if (internalName != null && !internalName.isEmpty() && internalName.charAt(0) != '[') {
            deps.add(internalName + ".class");
        }
    }
}
