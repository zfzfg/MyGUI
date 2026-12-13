package io.zfzfg.mygui.client.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Image files offered in the converter library ({@code .minecraft/mygui-images}). Only regular
 * files count: a folder named like an image (for example {@code textures.png}) would only fail
 * to load when chosen, so it is not offered. Every file is listed in sorted order, without a
 * cap, so scrolling reaches the last one however many images the folder holds.
 */
public final class ImageLibrary {
    private final Path dir;

    public ImageLibrary(Path dir) {
        this.dir = dir;
    }

    /** Sorted image files; a folder that cannot be listed simply has none. */
    public List<Path> files() {
        try (Stream<Path> entries = Files.list(dir)) {
            return entries.filter(Files::isRegularFile).filter(ImageLibrary::isImageFile).sorted().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private static boolean isImageFile(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg")
                || name.endsWith(".gif") || name.endsWith(".bmp");
    }
}
