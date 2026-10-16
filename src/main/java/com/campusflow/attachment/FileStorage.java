package com.campusflow.attachment;

import java.io.IOException;
import java.io.InputStream;

public interface FileStorage {
    StorageObject put(InputStream input, long size, String mediaType) throws IOException;

    InputStream open(String key) throws IOException;

    void delete(String key) throws IOException;

    record StorageObject(String key, long size, String mediaType) {}
}
