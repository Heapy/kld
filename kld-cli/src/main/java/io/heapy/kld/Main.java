package io.heapy.kld;

import java.nio.file.*;
import java.util.*;

/** Command line for the KLD distribution. */
public final class Main {
    private static final String HELP = """
            KLD — Kotlin/JVM static linker
              kld link INPUT.jar --stdlib kotlin-stdlib.jar -o OUTPUT.jar
              kld analyze INPUT.jar --stdlib kotlin-stdlib.jar [--mode error|warn]
              kld verify OUTPUT.jar [--mode error|warn]
              kld --version
            """;

    public static void main(String[] args) {
        try {
            if (args.length == 0 || args[0].equals("--help")) { System.out.print(HELP); return; }
            if (args[0].equals("--version")) { System.out.println("KLD " + Main.class.getPackage().getImplementationVersion()); return; }
            if (args.length < 2) throw new IllegalArgumentException(HELP);
            var input = Path.of(args[1]);
            var flags = new HashMap<String, String>();
            for (int i = 2; i < args.length; i += 2)
                if (i + 1 == args.length || flags.put(args[i], args[i + 1]) != null)
                    throw new IllegalArgumentException(HELP);
            var mode = Mode.parse(flags.getOrDefault("--mode", "error"));
            flags.remove("--mode");
            if ("verify".equals(args[0]) && flags.isEmpty()) {
                mode.check(() -> {
                    Linker.verify(input);
                    System.out.println("KLD verified " + input);
                }, System.err::println);
            } else if ("analyze".equals(args[0]) && flags.keySet().equals(Set.of("--stdlib"))) {
                mode.check(() -> {
                    var report = Linker.analyze(input, Path.of(flags.get("--stdlib")));
                    report.calls().forEach((signature, count) -> System.out.printf("%5d  %s%n", count, signature));
                    System.out.println(report.summary());
                }, System.err::println);
            } else if ("link".equals(args[0]) && flags.keySet().equals(Set.of("--stdlib", "-o"))) {
                if (mode != Mode.ERROR) throw new IllegalArgumentException("link requires error mode. Use analyze --mode warn for an audit.");
                var output = Path.of(flags.get("-o"));
                var report = Linker.link(input, Path.of(flags.get("--stdlib")), output);
                System.out.println(report.summary() + " -> " + output + " (" + Files.size(output) + " bytes)");
            } else throw new IllegalArgumentException(HELP);
        } catch (Exception ex) {
            System.err.println("kld: " + ex.getMessage());
            System.exit(1);
        }
    }

    private Main() {}
}
