package io.heapy.kld;

import java.nio.file.*;
import java.util.*;

public final class Main {
    private static final String HELP = """
            KLD — Kotlin/JVM static linker
              kld link INPUT.jar --stdlib kotlin-stdlib.jar -o OUTPUT.jar
              kld analyze INPUT.jar --stdlib kotlin-stdlib.jar
              kld verify OUTPUT.jar
              kld --version
            """;

    public static void main(String[] args) {
        try {
            if (args.length == 0 || args[0].equals("--help")) { System.out.print(HELP); return; }
            if (args[0].equals("--version")) { System.out.println("KLD " + Main.class.getPackage().getImplementationVersion()); return; }
            if (args.length < 2) throw new IllegalArgumentException(HELP);
            var input = Path.of(args[1]);
            var flags = new HashMap<String, Path>();
            for (int i = 2; i < args.length; i += 2)
                if (i + 1 == args.length || flags.put(args[i], Path.of(args[i + 1])) != null)
                    throw new IllegalArgumentException(HELP);
            if ("verify".equals(args[0]) && flags.isEmpty()) {
                Linker.verify(input);
                System.out.println("KLD verified " + input);
            } else if ("analyze".equals(args[0]) && flags.keySet().equals(Set.of("--stdlib"))) {
                var report = Linker.analyze(input, flags.get("--stdlib"));
                report.calls().forEach((signature, count) -> System.out.printf("%5d  %s%n", count, signature));
                System.out.println(report.summary());
            } else if ("link".equals(args[0]) && flags.keySet().equals(Set.of("--stdlib", "-o"))) {
                var report = Linker.link(input, flags.get("--stdlib"), flags.get("-o"));
                System.out.println(report.summary() + " -> " + flags.get("-o") + " (" + Files.size(flags.get("-o")) + " bytes)");
            } else throw new IllegalArgumentException(HELP);
        } catch (Exception ex) {
            System.err.println("kld: " + ex.getMessage());
            System.exit(1);
        }
    }

    private Main() {}
}
