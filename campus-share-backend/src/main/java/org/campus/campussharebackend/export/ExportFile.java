package org.campus.campussharebackend.export;

/**
 * 一次导出的结果：文件名、Content-Type 与二进制内容。
 */
public record ExportFile(String filename, String contentType, byte[] content) {
}
