package io.zfzfg.mygui.client.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ImageLibraryTest {
    @Test
    void aDirectoryNamedLikeAnImageIsNotListed(@TempDir Path dir) throws Exception {
        Files.createDirectory(dir.resolve("textures.png"));
        Files.writeString(dir.resolve("real.png"), "x");
        Files.writeString(dir.resolve("note.txt"), "x");
        assertEquals(List.of(dir.resolve("real.png")), new ImageLibrary(dir).files());
    }

    @Test
    void everyImageExtensionCountsWhateverItsCase(@TempDir Path dir) throws Exception {
        List<String> names = List.of("a.png", "b.jpg", "c.jpeg", "d.gif", "e.bmp", "UPPER.PNG");
        for (String name : names) Files.writeString(dir.resolve(name), "x");
        List<String> listed = new ImageLibrary(dir).files().stream()
                .map(p -> p.getFileName().toString()).toList();
        assertEquals(names.stream().sorted().toList(), listed);
    }

    @Test
    void moreThan200FilesAreAllListedAndScrollingReachesTheLastOne(@TempDir Path dir) throws Exception {
        int count = 205;
        for (int i = 0; i < count; i++) Files.writeString(dir.resolve(String.format("img%03d.png", i)), "x");

        List<Path> files = new ImageLibrary(dir).files();

        assertEquals(count, files.size());
        assertEquals("img000.png", files.getFirst().getFileName().toString());
        assertEquals("img204.png", files.getLast().getFileName().toString());
        // The scroll window at its lowest position ends exactly at the last file.
        int rows = 20;
        int maxFirst = RowScroll.maxFirst(files.size(), rows);
        assertEquals(files.getLast(), files.get(maxFirst + rows - 1));
    }

    @Test
    void listingAgainPicksUpFilesAddedSinceTheLastListing(@TempDir Path dir) throws Exception {
        ImageLibrary library = new ImageLibrary(dir);
        assertEquals(List.of(), library.files());
        Files.writeString(dir.resolve("later.png"), "x");
        assertEquals(List.of(dir.resolve("later.png")), library.files());
    }

    @Test
    void aMissingFolderListsNoFiles(@TempDir Path dir) {
        assertEquals(List.of(), new ImageLibrary(dir.resolve("missing")).files());
    }
}
