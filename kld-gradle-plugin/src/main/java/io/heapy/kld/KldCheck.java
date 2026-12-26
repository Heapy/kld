package io.heapy.kld;

import java.io.IOException;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.*;
import org.gradle.work.DisableCachingByDefault;

/** Read-only compatibility audit. Re-emit diagnostics on every invocation. */
@DisableCachingByDefault(because = "An audit has no output files")
public abstract class KldCheck extends DefaultTask {
    @InputFile @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getInputJar();

    @InputFile @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getStdlib();

    @Input public abstract Property<Mode> getMode();

    @TaskAction public void audit() throws IOException {
        getMode().get().check(() -> {
            var report = Linker.analyze(getInputJar().get().getAsFile().toPath(), getStdlib().get().getAsFile().toPath());
            getLogger().lifecycle(report.summary() + " (audit only)");
        }, getLogger()::warn);
    }
}
