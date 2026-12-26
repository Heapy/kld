package io.heapy.kld;

import org.gradle.api.*;
import org.gradle.api.file.*;
import org.gradle.api.tasks.*;

import java.io.IOException;

@CacheableTask
public abstract class KldLink extends DefaultTask {
    @InputFile @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getInputJar();

    @InputFile @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getStdlib();

    @OutputFile
    public abstract RegularFileProperty getOutputJar();

    @Input
    public String getLinkerJdk() { return Runtime.version().toString(); }

    @TaskAction
    public void link() throws IOException {
        var report = Linker.link(getInputJar().get().getAsFile().toPath(),
                getStdlib().get().getAsFile().toPath(), getOutputJar().get().getAsFile().toPath());
        getLogger().lifecycle(report.summary());
    }
}
