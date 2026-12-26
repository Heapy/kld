package io.heapy.kld;

import java.io.File;
import java.util.List;
import org.apache.maven.plugin.*;

/** Link the package-phase JAR against Maven's resolved Kotlin runtime. */
public final class LinkMojo extends AbstractMojo {
    private String mode;
    private File input;
    private File output;
    private File stdlib;
    private List<String> runtimeClasspath;

    public void execute() throws MojoExecutionException {
        try {
            if (stdlib == null) {
                var files = runtimeClasspath.stream().map(File::new)
                        .filter(f -> f.getName().matches("kotlin-stdlib-\\d+\\.\\d+\\.\\d+\\.jar")).toList();
                if (files.size() != 1) throw new IllegalArgumentException("Expected one kotlin-stdlib JAR. Set -Dkld.stdlib=PATH");
                stdlib = files.getFirst();
            }
            if (Mode.parse(mode) == Mode.WARN) {
                Mode.WARN.check(() -> getLog().info(Linker.analyze(input.toPath(), stdlib.toPath()).summary()
                        + " (audit only)"), getLog()::warn);
            } else {
                getLog().info(Linker.link(input.toPath(), stdlib.toPath(), output.toPath()).summary());
            }
        } catch (Exception e) {
            throw new MojoExecutionException("KLD: " + e.getMessage(), e);
        }
    }
}
