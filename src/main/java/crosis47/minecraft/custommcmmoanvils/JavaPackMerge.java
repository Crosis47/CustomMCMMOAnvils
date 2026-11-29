package crosis47.minecraft.custommcmmoanvils;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.ProviderNotFoundException;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class JavaPackMerge {
    private static final LocalDateTime ENTRY_TIME = LocalDateTime.of(2000, 1, 1, 0, 0);

    private JavaPackMerge() {
    }

    static Path build(Path bundled, List<Path> additionalPacks) throws IOException {
        var destination = bundled.resolveSibling("combined-java.zip").toAbsolutePath().normalize();
        var pending = Files.createTempFile(destination.getParent(), "combined-java-", ".tmp");
        try {
            var written = new HashMap<String, Asset>();
            try (var output = new ZipOutputStream(Files.newOutputStream(pending))) {
                addSource(bundled, true, output, written);
                for (var source : additionalPacks) {
                    if (source.equals(destination) || (Files.exists(source) && Files.exists(destination)
                            && Files.isSameFile(source, destination))) {
                        throw new IOException("The combined pack cannot be one of its own inputs: " + source);
                    }
                    addSource(source, false, output, written);
                }
            }
            try {
                Files.move(pending, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(pending, destination, StandardCopyOption.REPLACE_EXISTING);
            }
            return destination;
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private static void addSource(Path source, boolean bundled, ZipOutputStream output, Map<String, Asset> written)
            throws IOException {
        try {
            if (Files.isDirectory(source)) {
                addRoot(source, source, bundled, output, written);
            } else {
                try (var zip = FileSystems.newFileSystem(source)) {
                    addRoot(source, zip.getPath("/"), bundled, output, written);
                }
            }
        } catch (IOException | ProviderNotFoundException e) {
            throw new IOException("Could not merge Java resource pack " + source + ": " + e.getMessage(), e);
        }
    }

    private static void addRoot(Path source, Path root, boolean bundled, ZipOutputStream output,
                                Map<String, Asset> written) throws IOException {
        var metadata = readMetadata(root.resolve("pack.mcmeta"));
        if (bundled) {
            metadata.getAsJsonObject("pack").addProperty("description", "Server resource pack");
            output.putNextEntry(entry("pack.mcmeta"));
            output.write(metadata.toString().getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
            var icon = root.resolve("pack.png");
            if (Files.isRegularFile(icon)) {
                output.putNextEntry(entry("pack.png"));
                Files.copy(icon, output);
                output.closeEntry();
            }
        }

        var assets = root.resolve("assets");
        if (!Files.exists(assets)) {
            return;
        }
        try (var files = Files.walk(assets)) {
            for (var file : files.filter(Files::isRegularFile).sorted().toList()) {
                var name = root.relativize(file).toString().replace(root.getFileSystem().getSeparator(), "/");
                copyAsset(source, file, name, output, written);
            }
        }
    }

    private static JsonObject readMetadata(Path path) throws IOException {
        try (var reader = Files.newBufferedReader(path)) {
            var parsed = JsonParser.parseReader(reader);
            if (!(parsed instanceof JsonObject metadata) || !(metadata.get("pack") instanceof JsonObject)) {
                throw new IOException("pack.mcmeta is missing a pack section.");
            }
            if (metadata.has("overlays") || metadata.has("filter")) {
                throw new IOException("Packs with overlays or filters must be delivered separately.");
            }
            return metadata;
        } catch (JsonParseException e) {
            throw new IOException("Invalid pack.mcmeta.", e);
        }
    }

    private static void copyAsset(Path source, Path file, String name, ZipOutputStream output,
                                  Map<String, Asset> written) throws IOException {
        var previous = written.get(name);
        var digest = sha256();
        try (var input = new DigestInputStream(Files.newInputStream(file), digest)) {
            if (previous != null) {
                input.transferTo(OutputStream.nullOutputStream());
            } else {
                output.putNextEntry(entry(name));
                input.transferTo(output);
                output.closeEntry();
            }
        }
        var hash = digest.digest();
        if (previous == null) {
            written.put(name, new Asset(source, hash));
        } else if (!Arrays.equals(previous.hash(), hash)) {
            throw new IOException("Conflicting asset " + name + " also appears in " + previous.source() + ".");
        }
    }

    private static ZipEntry entry(String name) {
        var entry = new ZipEntry(name);
        entry.setTimeLocal(ENTRY_TIME);
        return entry;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable.", e);
        }
    }

    private record Asset(Path source, byte[] hash) {
    }
}
