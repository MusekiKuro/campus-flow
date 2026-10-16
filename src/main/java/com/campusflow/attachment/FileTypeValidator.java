package com.campusflow.attachment;

import com.campusflow.shared.ApiException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.mime.MimeTypes;
import org.w3c.dom.Document;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

@Component
public class FileTypeValidator {

    private static final String PDF = "application/pdf";
    private static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final String PPTX = "application/vnd.openxmlformats-officedocument.presentationml.presentation";
    private static final String PNG = "image/png";
    private static final String JPEG = "image/jpeg";
    private static final String ZIP = "application/zip";
    private static final long MAX_UNCOMPRESSED_BYTES = 40L * 1024 * 1024;
    private static final int MAX_ZIP_ENTRIES = 256;
    private static final MimeTypes MIME_TYPES = loadMimeTypes();

    public String validate(String filename, String suppliedType, byte[] bytes) {
        if (filename == null || filename.isBlank() || filename.codePointCount(0, filename.length()) > 255 || bytes.length == 0)
            throw invalid();
        if (bytes.length > 20_971_520) throw tooLarge();
        String extension = extension(filename);
        String expected = switch (extension) {
            case "pdf" -> PDF;
            case "docx" -> DOCX;
            case "pptx" -> PPTX;
            case "png" -> PNG;
            case "jpg", "jpeg" -> JPEG;
            case "zip" -> ZIP;
            default -> throw invalid();
        };
        if (!expected.equals(normalizeMediaType(suppliedType))) throw invalid();

        boolean valid = switch (expected) {
            case PDF -> validPdf(bytes);
            case DOCX, PPTX, ZIP -> validZip(bytes, expected);
            case PNG -> validPng(bytes);
            case JPEG -> validJpeg(bytes);
            default -> false;
        };
        if (!valid) throw invalid();
        return expected;
    }

    private static String extension(String filename) {
        String leaf = filename.substring(Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\')) + 1);
        int dot = leaf.lastIndexOf('.');
        if (dot <= 0 || dot == leaf.length() - 1) throw invalid();
        return leaf.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String normalizeMediaType(String suppliedType) {
        if (suppliedType == null || suppliedType.isBlank()) throw invalid();
        try {
            MediaType parsed = MediaType.parseMediaType(suppliedType);
            if (parsed.isWildcardType() || parsed.isWildcardSubtype()) throw invalid();
            return parsed.getType().toLowerCase(Locale.ROOT) + "/" + parsed.getSubtype().toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException exception) {
            throw invalid();
        }
    }

    private static boolean validPdf(byte[] bytes) {
        try (InputStream input = new ByteArrayInputStream(bytes)) {
            return PDF.equals(MIME_TYPES.detect(input, new Metadata()).toString());
        } catch (IOException exception) {
            return false;
        }
    }

    private static MimeTypes loadMimeTypes() {
        return MimeTypes.getDefaultMimeTypes();
    }

    private static boolean validPng(byte[] bytes) {
        byte[] signature = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};
        if (bytes.length < 8 || !startsWith(bytes, signature)) return false;
        int offset = 8;
        boolean header = false;
        boolean data = false;
        while (offset + 12 <= bytes.length) {
            long length = Integer.toUnsignedLong(ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.BIG_ENDIAN).getInt());
            if (length > bytes.length || length > Integer.MAX_VALUE || offset + 12L + length > bytes.length) return false;
            int typeOffset = offset + 4;
            String type = new String(bytes, typeOffset, 4, StandardCharsets.US_ASCII);
            CRC32 crc = new CRC32();
            crc.update(bytes, typeOffset, Math.toIntExact(length + 4));
            long expectedCrc = Integer.toUnsignedLong(ByteBuffer.wrap(bytes, typeOffset + 4 + Math.toIntExact(length), 4)
                .order(ByteOrder.BIG_ENDIAN).getInt());
            if (crc.getValue() != expectedCrc) return false;
            if (!header) {
                if (!"IHDR".equals(type) || length != 13) return false;
                long width = Integer.toUnsignedLong(ByteBuffer.wrap(bytes, typeOffset + 4, 4).order(ByteOrder.BIG_ENDIAN).getInt());
                long height = Integer.toUnsignedLong(ByteBuffer.wrap(bytes, typeOffset + 8, 4).order(ByteOrder.BIG_ENDIAN).getInt());
                if (width == 0 || height == 0) return false;
                header = true;
            } else if ("IHDR".equals(type)) {
                return false;
            }
            if ("IDAT".equals(type)) data = true;
            offset += Math.toIntExact(12 + length);
            if ("IEND".equals(type)) return header && data && length == 0 && offset == bytes.length;
        }
        return false;
    }

    private static boolean validJpeg(byte[] bytes) {
        if (bytes.length < 12 || unsigned(bytes[0]) != 0xFF || unsigned(bytes[1]) != 0xD8) return false;
        int offset = 2;
        boolean frame = false;
        boolean scan = false;
        while (offset < bytes.length) {
            if (unsigned(bytes[offset]) != 0xFF) return false;
            while (offset < bytes.length && unsigned(bytes[offset]) == 0xFF) offset++;
            if (offset >= bytes.length) return false;
            int marker = unsigned(bytes[offset++]);
            if (marker == 0xD9) return frame && scan && offset == bytes.length;
            if (marker == 0x00 || marker == 0xD8) return false;
            if (marker >= 0xD0 && marker <= 0xD7 || marker == 0x01) continue;
            if (offset + 2 > bytes.length) return false;
            int segmentLength = (unsigned(bytes[offset]) << 8) | unsigned(bytes[offset + 1]);
            if (segmentLength < 2 || offset + segmentLength > bytes.length) return false;
            int segment = offset + 2;
            if (isStartOfFrame(marker)) {
                if (segmentLength < 8) return false;
                int height = (unsigned(bytes[segment + 1]) << 8) | unsigned(bytes[segment + 2]);
                int width = (unsigned(bytes[segment + 3]) << 8) | unsigned(bytes[segment + 4]);
                int components = unsigned(bytes[segment + 5]);
                if (width == 0 || height == 0 || components == 0 || segmentLength != 8 + 3 * components) return false;
                frame = true;
            }
            if (marker == 0xDA) {
                if (!frame || segmentLength < 6) return false;
                scan = true;
                offset += segmentLength;
                while (offset < bytes.length) {
                    if (unsigned(bytes[offset++]) != 0xFF) continue;
                    while (offset < bytes.length && unsigned(bytes[offset]) == 0xFF) offset++;
                    if (offset >= bytes.length) return false;
                    int scanMarker = unsigned(bytes[offset]);
                    if (scanMarker == 0x00 || scanMarker >= 0xD0 && scanMarker <= 0xD7) {
                        offset++;
                        continue;
                    }
                    offset--;
                    break;
                }
            } else {
                offset += segmentLength;
            }
        }
        return false;
    }

    private static boolean isStartOfFrame(int marker) {
        return marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
    }

    private static boolean validZip(byte[] bytes, String mediaType) {
        int eocd = findEndOfCentralDirectory(bytes);
        if (eocd < 0) return false;
        long centralSize = Integer.toUnsignedLong(readInt(bytes, eocd + 12));
        long centralOffset = Integer.toUnsignedLong(readInt(bytes, eocd + 16));
        if (centralOffset + centralSize > eocd) return false;

        Set<String> names = new HashSet<>();
        byte[] contentTypes = null;
        byte[] wordPart = null;
        byte[] presentationPart = null;
        long uncompressed = 0;
        int count = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = zip.getNextEntry()) != null) {
                if (++count > MAX_ZIP_ENTRIES || !safeEntryName(entry.getName()) || !names.add(entry.getName())) return false;
                ByteArrayOutputStream capture = null;
                if ("[Content_Types].xml".equals(entry.getName()) || "word/document.xml".equals(entry.getName()) ||
                    "ppt/presentation.xml".equals(entry.getName())) capture = new ByteArrayOutputStream();
                long entryBytes = 0;
                int read;
                while ((read = zip.read(buffer)) != -1) {
                    entryBytes += read;
                    uncompressed += read;
                    if (entryBytes > MAX_UNCOMPRESSED_BYTES || uncompressed > MAX_UNCOMPRESSED_BYTES) return false;
                    if (capture != null) {
                        if (entryBytes > 2 * 1024 * 1024) return false;
                        capture.write(buffer, 0, read);
                    }
                }
                zip.closeEntry();
                if (capture != null) {
                    if ("[Content_Types].xml".equals(entry.getName())) contentTypes = capture.toByteArray();
                    else if ("word/document.xml".equals(entry.getName())) wordPart = capture.toByteArray();
                    else presentationPart = capture.toByteArray();
                }
            }
        } catch (IOException exception) {
            return false;
        }
        if (count == 0) return false;
        if (ZIP.equals(mediaType)) return true;
        String mainName = DOCX.equals(mediaType) ? "word/document.xml" : "ppt/presentation.xml";
        String mainContentType = DOCX.equals(mediaType)
            ? "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"
            : "application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml";
        byte[] mainPart = DOCX.equals(mediaType) ? wordPart : presentationPart;
        String namespace = DOCX.equals(mediaType)
            ? "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
            : "http://schemas.openxmlformats.org/presentationml/2006/main";
        String rootName = DOCX.equals(mediaType) ? "document" : "presentation";
        return contentTypes != null && mainPart != null && hasContentType(contentTypes, mainName, mainContentType) &&
            hasXmlRoot(mainPart, namespace, rootName);
    }

    private static boolean safeEntryName(String name) {
        return !name.startsWith("/") && !name.contains("\\") && !name.equals("..") &&
            !name.startsWith("../") && !name.contains("/../") && !name.endsWith("/..");
    }

    private static boolean hasContentType(byte[] bytes, String partName, String contentType) {
        try {
            Document document = secureXmlBuilder().parse(new ByteArrayInputStream(bytes));
            if (!"Types".equals(document.getDocumentElement().getLocalName()) ||
                !"http://schemas.openxmlformats.org/package/2006/content-types".equals(document.getDocumentElement().getNamespaceURI()))
                return false;
            var overrides = document.getElementsByTagNameNS("http://schemas.openxmlformats.org/package/2006/content-types", "Override");
            for (int index = 0; index < overrides.getLength(); index++) {
                var override = (org.w3c.dom.Element) overrides.item(index);
                if (("/" + partName).equals(override.getAttribute("PartName")) &&
                    contentType.equals(override.getAttribute("ContentType"))) return true;
            }
            return false;
        } catch (Exception exception) {
            return false;
        }
    }

    private static boolean hasXmlRoot(byte[] bytes, String namespace, String localName) {
        try {
            Document document = secureXmlBuilder().parse(new ByteArrayInputStream(bytes));
            return localName.equals(document.getDocumentElement().getLocalName()) &&
                namespace.equals(document.getDocumentElement().getNamespaceURI());
        } catch (Exception exception) {
            return false;
        }
    }

    private static DocumentBuilder secureXmlBuilder() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        return factory.newDocumentBuilder();
    }

    private static int findEndOfCentralDirectory(byte[] bytes) {
        int earliest = Math.max(0, bytes.length - 65_557);
        for (int index = bytes.length - 22; index >= earliest; index--) {
            if (unsigned(bytes[index]) == 0x50 && unsigned(bytes[index + 1]) == 0x4B &&
                unsigned(bytes[index + 2]) == 0x05 && unsigned(bytes[index + 3]) == 0x06) {
                int commentLength = (unsigned(bytes[index + 20]) << 8) | unsigned(bytes[index + 21]);
                if (index + 22 + commentLength == bytes.length) return index;
            }
        }
        return -1;
    }

    private static int readInt(byte[] bytes, int offset) {
        return ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
    }

    private static int unsigned(byte value) {
        return value & 0xFF;
    }

    private static boolean startsWith(byte[] input, byte[] prefix) {
        if (input.length < prefix.length) return false;
        for (int index = 0; index < prefix.length; index++) if (input[index] != prefix[index]) return false;
        return true;
    }

    private static boolean contains(byte[] input, byte[] needle, int from, int to) {
        for (int i = from; i <= to - needle.length; i++) {
            boolean same = true;
            for (int j = 0; j < needle.length; j++) if (input[i + j] != needle[j]) { same = false; break; }
            if (same) return true;
        }
        return false;
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "attachment.invalid");
    }

    private static ApiException tooLarge() {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "attachment.tooLarge");
    }
}
