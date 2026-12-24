package com.oryavena.patient;

import com.oryavena.common.AppProperties;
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

    void put(UUID key, byte[] data) {
        try {
            Files.createDirectories(dir);
            Files.write(dir.resolve(key.toString()), crypto.encrypt(data));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    byte[] get(UUID key) {
        try {
            return crypto.decrypt(Files.readAllBytes(dir.resolve(key.toString())));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void delete(UUID key) {
        try {
            Files.deleteIfExists(dir.resolve(key.toString()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
