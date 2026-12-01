package com.cowork.dataaccess.integration;

import com.cowork.config.UploadProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Lưu ảnh vào thư mục trên máy chủ. Thay bằng S3 / MinIO khi chạy nhiều server. */
@Component
public class FileStorage {

    private final Path directory;

    FileStorage(UploadProperties properties) {
        this.directory = Path.of(properties.directory()).toAbsolutePath().normalize();
    }

    /** Ghi file với tên ngẫu nhiên (không dùng tên người dùng gửi lên), trả về đường dẫn URL. */
    public String store(byte[] content, String extension) {
        String name = UUID.randomUUID() + "." + extension;
        try {
            Files.createDirectories(directory);
            Files.write(directory.resolve(name), content);
        } catch (IOException e) {
            throw new UncheckedIOException("Không lưu được ảnh", e);
        }
        return "/uploads/" + name;
    }
}
