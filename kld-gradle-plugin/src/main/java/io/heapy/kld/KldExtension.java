package io.heapy.kld;

import org.gradle.api.provider.Property;

/** Controls implicit assembly. Explicit linking and publishing are always strict. */
public interface KldExtension {
    Property<String> getMode();
}
