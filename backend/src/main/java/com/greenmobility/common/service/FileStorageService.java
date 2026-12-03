package com.greenmobility.common.service;

import com.greenmobility.common.exception.BadRequestException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Iterator;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class FileStorageService {

    private static final Logger log = LoggerFactory.getLogger(FileStorageService.class);
    private final Path rootLocation;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(".jpg", ".jpeg", ".png", ".webp");
    private static final int MAX_IMAGE_DIMENSION = 1920;
    private static final float JPEG_COMPRESSION_QUALITY = 0.80f;

    public FileStorageService(@Value("${storage.upload-dir:./uploads}") String uploadDir) {
        this.rootLocation = Paths.get(uploadDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.rootLocation);
        } catch (IOException e) {
            throw new RuntimeException("Không thể khởi tạo thư mục lưu trữ uploads: " + e.getMessage(), e);
        }
    }

    public String storeFile(MultipartFile file, String subDirectory) {
        return storeFile(file, subDirectory, null);
    }

    public String storeFile(MultipartFile file, String subDirectory, String fileNamePrefix) {
        if (file == null || file.isEmpty()) {
            return null;
        }

        String originalFilename = file.getOriginalFilename();
        String extension = "";
        if (originalFilename != null && originalFilename.contains(".")) {
            extension = originalFilename.substring(originalFilename.lastIndexOf(".")).toLowerCase();
        }

        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new BadRequestException("Định dạng tệp không được hỗ trợ. Chỉ chấp nhận các định dạng ảnh: JPG, JPEG, PNG, WEBP");
        }

        try {
            Path targetDir = rootLocation.resolve(subDirectory).normalize();
            if (!targetDir.startsWith(rootLocation)) {
                throw new BadRequestException("Đường dẫn lưu trữ không hợp lệ");
            }
            Files.createDirectories(targetDir);

            String filename;
            long timestamp = System.currentTimeMillis();
            if (fileNamePrefix != null && !fileNamePrefix.isBlank()) {
                filename = fileNamePrefix + "_" + timestamp + extension;
            } else {
                filename = UUID.randomUUID().toString() + extension;
            }

            Path targetLocation = targetDir.resolve(filename);

            // Tối ưu nén ảnh trước khi lưu trữ
            boolean compressed = tryCompressAndSaveImage(file, targetLocation);
            if (!compressed) {
                Files.copy(file.getInputStream(), targetLocation, StandardCopyOption.REPLACE_EXISTING);
            }

            // Chuẩn hóa path trả về dạng /uploads/{subDirectory}/{filename}
            String normalizedSub = subDirectory.replace("\\", "/");
            if (!normalizedSub.startsWith("/")) {
                normalizedSub = "/" + normalizedSub;
            }
            if (normalizedSub.endsWith("/")) {
                normalizedSub = normalizedSub.substring(0, normalizedSub.length() - 1);
            }

            return "/uploads" + normalizedSub + "/" + filename;
        } catch (IOException ex) {
            throw new RuntimeException("Lỗi lưu trữ tệp tin: " + ex.getMessage(), ex);
        }
    }

    /**
     * Tối ưu hóa nén ảnh 2 tầng:
     * 1. Smart Resize: Giới hạn cạnh lớn nhất về tối đa 1920px (Full HD) với Bilinear/Bicubic Interpolation.
     * 2. Lossy Compression: Nén JPEG với hệ số chất lượng Q = 0.80 (80%).
     * Tiết kiệm 80% - 90% dung lượng lưu trữ so với ảnh gốc từ camera điện thoại.
     */
    private boolean tryCompressAndSaveImage(MultipartFile file, Path targetLocation) {
        try {
            byte[] bytes = file.getBytes();
            BufferedImage original = ImageIO.read(new ByteArrayInputStream(bytes));
            if (original == null) {
                return false;
            }

            // Tự động xoay ảnh theo thẻ EXIF Orientation (khắc phục ảnh chụp từ iPhone/Android bị nằm ngang sau khi ImageIO loại bỏ EXIF)
            int exifOrientation = readJpegExifOrientation(bytes);
            if (exifOrientation > 1) {
                original = applyExifOrientation(original, exifOrientation);
            }

            int origWidth = original.getWidth();
            int origHeight = original.getHeight();

            int targetWidth = origWidth;
            int targetHeight = origHeight;

            if (origWidth > MAX_IMAGE_DIMENSION || origHeight > MAX_IMAGE_DIMENSION) {
                if (origWidth > origHeight) {
                    targetWidth = MAX_IMAGE_DIMENSION;
                    targetHeight = (int) (((double) origHeight / origWidth) * MAX_IMAGE_DIMENSION);
                } else {
                    targetHeight = MAX_IMAGE_DIMENSION;
                    targetWidth = (int) (((double) origWidth / origHeight) * MAX_IMAGE_DIMENSION);
                }
            }

            BufferedImage resized = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = resized.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.drawImage(original, 0, 0, targetWidth, targetHeight, null);
            g.dispose();

            Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
            if (!writers.hasNext()) {
                writers = ImageIO.getImageWritersByFormatName("jpeg");
            }

            if (!writers.hasNext()) {
                ImageIO.write(resized, "jpg", targetLocation.toFile());
                return true;
            }

            ImageWriter writer = writers.next();
            try (OutputStream os = new FileOutputStream(targetLocation.toFile());
                 ImageOutputStream ios = ImageIO.createImageOutputStream(os)) {
                writer.setOutput(ios);
                ImageWriteParam param = writer.getDefaultWriteParam();
                if (param.canWriteCompressed()) {
                    param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                    param.setCompressionQuality(JPEG_COMPRESSION_QUALITY);
                }
                writer.write(null, new IIOImage(resized, null, null), param);
            } finally {
                writer.dispose();
            }

            long originalSize = bytes.length;
            long compressedSize = Files.size(targetLocation);
            double savingPercent = (1.0 - ((double) compressedSize / originalSize)) * 100.0;
            log.info("Tối ưu nén ảnh: {} -> {} bytes (giảm {:.1f}%)", originalSize, compressedSize, savingPercent);
            return true;
        } catch (Exception e) {
            log.warn("Không thể nén ảnh tự động, sử dụng ảnh nguyên bản: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Đọc thẻ EXIF Orientation (Tag 0x0112) trực tiếp từ JPEG APP1 header.
     * Trả về 1..8 (1 = bình thường, 6 = xoay 90° CW, 8 = xoay 270° CW, 3 = xoay 180°).
     */
    private int readJpegExifOrientation(byte[] data) {
        if (data == null || data.length < 12) return 1;
        // Kiểm tra JPEG SOI marker: 0xFF 0xD8
        if ((data[0] & 0xFF) != 0xFF || (data[1] & 0xFF) != 0xD8) return 1;

        int pos = 2;
        while (pos + 4 < data.length) {
            if ((data[pos] & 0xFF) != 0xFF) break;
            int marker = data[pos + 1] & 0xFF;
            pos += 2;

            // Skip padding 0xFF bytes or standalone markers
            if (marker == 0xFF) {
                pos--;
                continue;
            }
            if (marker == 0xD9 || marker == 0xDA) break; // EOI or SOS

            int segmentLength = ((data[pos] & 0xFF) << 8) | (data[pos + 1] & 0xFF);
            if (segmentLength < 2 || pos + segmentLength > data.length) break;

            // APP1 marker (0xE1) chứa EXIF
            if (marker == 0xE1 && segmentLength >= 14) {
                int exifStart = pos + 2;
                // Kiểm tra chữ ký "Exif\0\0"
                if (data[exifStart] == 'E' && data[exifStart + 1] == 'x'
                        && data[exifStart + 2] == 'i' && data[exifStart + 3] == 'f'
                        && data[exifStart + 4] == 0 && data[exifStart + 5] == 0) {
                    int tiffStart = exifStart + 6;
                    if (tiffStart + 8 > data.length) return 1;

                    boolean littleEndian = (data[tiffStart] == 'I' && data[tiffStart + 1] == 'I');
                    boolean bigEndian = (data[tiffStart] == 'M' && data[tiffStart + 1] == 'M');
                    if (!littleEndian && !bigEndian) return 1;

                    int ifdOffset = readInt32(data, tiffStart + 4, littleEndian);
                    int ifdPos = tiffStart + ifdOffset;
                    if (ifdPos < tiffStart || ifdPos + 2 > data.length) return 1;

                    int entryCount = readUint16(data, ifdPos, littleEndian);
                    int entryPos = ifdPos + 2;
                    for (int i = 0; i < entryCount && entryPos + 12 <= data.length; i++, entryPos += 12) {
                        int tag = readUint16(data, entryPos, littleEndian);
                        if (tag == 0x0112) { // Orientation tag
                            int orientation = readUint16(data, entryPos + 8, littleEndian);
                            return (orientation >= 1 && orientation <= 8) ? orientation : 1;
                        }
                    }
                }
            }
            pos += segmentLength;
        }
        return 1;
    }

    private int readUint16(byte[] data, int offset, boolean littleEndian) {
        if (littleEndian) {
            return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
        }
        return ((data[offset] & 0xFF) << 8) | (data[offset + 1] & 0xFF);
    }

    private int readInt32(byte[] data, int offset, boolean littleEndian) {
        if (littleEndian) {
            return (data[offset] & 0xFF)
                    | ((data[offset + 1] & 0xFF) << 8)
                    | ((data[offset + 2] & 0xFF) << 16)
                    | ((data[offset + 3] & 0xFF) << 24);
        }
        return ((data[offset] & 0xFF) << 24)
                | ((data[offset + 1] & 0xFF) << 16)
                | ((data[offset + 2] & 0xFF) << 8)
                | (data[offset + 3] & 0xFF);
    }

    private BufferedImage applyExifOrientation(BufferedImage image, int orientation) {
        int w = image.getWidth();
        int h = image.getHeight();
        boolean swapDimensions = (orientation >= 5 && orientation <= 8);
        int newW = swapDimensions ? h : w;
        int newH = swapDimensions ? w : h;

        AffineTransform tx = new AffineTransform();
        switch (orientation) {
            case 2: // Flip horizontally
                tx.scale(-1.0, 1.0);
                tx.translate(-w, 0);
                break;
            case 3: // Rotate 180
                tx.translate(w, h);
                tx.rotate(Math.PI);
                break;
            case 4: // Flip vertically
                tx.scale(1.0, -1.0);
                tx.translate(0, -h);
                break;
            case 5: // Transpose (Rotate 90 CW + Flip horizontally)
                tx.rotate(Math.PI / 2);
                tx.scale(1.0, -1.0);
                break;
            case 6: // Rotate 90 CW
                tx.translate(h, 0);
                tx.rotate(Math.PI / 2);
                break;
            case 7: // Transverse (Rotate 270 CW + Flip horizontally)
                tx.scale(-1.0, 1.0);
                tx.translate(-h, 0);
                tx.translate(0, w);
                tx.rotate(3 * Math.PI / 2);
                break;
            case 8: // Rotate 270 CW (90 CCW)
                tx.translate(0, w);
                tx.rotate(3 * Math.PI / 2);
                break;
            default:
                return image;
        }

        BufferedImage rotated = new BufferedImage(newW, newH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rotated.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(image, tx, null);
        g.dispose();
        return rotated;
    }
}
