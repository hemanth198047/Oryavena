package com.oryavena.common;

import com.oryavena.security.Crypto;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Encrypted files on local disk. An S3-compatible adapter is needed before multi-instance deployment. */
@Component
public class DocumentStorage {
    private final Path dir;
    private final Crypto crypto;

    public DocumentStorage(AppProperties props, Crypto crypto) {
        this.dir = Path.of(props.storageDir());
        this.crypto = crypto;
    }

    public void put(UUID key, byte[] data) {
        try {
            Files.createDirectories(dir);
            Files.write(dir.resolve(key.toString()), crypto.encrypt(data));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public byte[] get(UUID key) {
        try {
            return crypto.decrypt(Files.readAllBytes(dir.resolve(key.toString())));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void delete(UUID key) {
        try {
            Files.deleteIfExists(dir.resolve(key.toString()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Type is decided by content, never by the client's file name or header. */
    public static String sniff(byte[] d) {
        if (starts(d, 0x25, 0x50, 0x44, 0x46, 0x2D)) return "application/pdf";
        if (starts(d, 0x89, 0x50, 0x4E, 0x47)) return "image/png";
        if (starts(d, 0xFF, 0xD8, 0xFF)) return "image/jpeg";
        throw ApiException.badRequest("FILE_TYPE", "Only PDF, PNG and JPEG files can be uploaded.");
    }

    private static boolean starts(byte[] d, int... magic) {
        if (d.length < magic.length) return false;
        for (int i = 0; i < magic.length; i++) {
            if ((d[i] & 0xff) != magic[i]) return false;
        }
        return true;
    }
}
