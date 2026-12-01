package com.cowork.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Ảnh đính kèm ticket (FR-SVC-02), đọc từ mục {@code upload:} trong application.yml.
 *
 * @param directory      thư mục lưu ảnh trên máy chủ
 * @param maxFilesPerTicket số ảnh tối đa của một ticket
 */
@ConfigurationProperties(prefix = "upload")
public record UploadProperties(@DefaultValue("./uploads") String directory, @DefaultValue("5") int maxFilesPerTicket) {
}
