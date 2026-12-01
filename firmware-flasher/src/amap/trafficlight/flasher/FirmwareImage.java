package amap.trafficlight.flasher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

final class FirmwareImage {
    static final int MAX_SIZE = 4 * 1024 * 1024;
    private static final int PARTITIONS = 0x8000;
    private static final int APPLICATION = 0x10000;

    enum Chip {
        C3(5, "ESP32-C3", "c3");

        final int id;
        final String label;
        final String asset;

        Chip(int id, String label, String asset) {
            this.id = id;
            this.label = label;
            this.asset = asset;
        }

        static Chip fromId(int id) throws IOException {
            for (Chip chip : values()) {
                if (chip.id == id) return chip;
            }
            throw new IOException("仅支持 ESP32-C3（收到芯片 ID " + id + "）");
        }
    }

    static final class Segment {
        final int address;
        final byte[] data;

        Segment(int address, byte[] data) {
            this.address = address;
            this.data = data;
        }
    }

    final Chip chip;
    final Segment[] segments;
    final int bytes;

    private FirmwareImage(Chip chip, Segment... segments) {
        this.chip = chip;
        this.segments = segments;
        int total = 0;
        for (Segment segment : segments) total += segment.data.length;
        bytes = total;
    }

    static FirmwareImage fromMerged(InputStream input, Chip bundledChip) throws IOException {
        byte[] image = readImage(input);
        if (image.length < APPLICATION + 24 || u8(image, 0) != 0xe9
                || u16(image, PARTITIONS) != 0x50aa || u8(image, APPLICATION) != 0xe9) {
            throw new IOException("请选择包含引导程序、分区表和应用的合并烧录文件（.merged.bin）");
        }
        Chip chip = Chip.fromId(u16(image, 12));
        if ((bundledChip != null && chip != bundledChip) || u16(image, APPLICATION + 12) != chip.id) {
            throw new IOException("固件引导程序和应用的芯片型号不一致");
        }
        if ((u8(image, 3) >> 4) != 2) {
            throw new IOException("固件引导程序须使用 4 MB Flash 配置");
        }
        int appLimit = applicationLimit(image);
        int bootEnd = verifyEspImage(image, 0, PARTITIONS);
        int appEnd = verifyEspImage(image, APPLICATION, Math.min(appLimit, image.length));
        if (bundledChip == null) {
            return new FirmwareImage(chip, new Segment(0, image));
        }
        return new FirmwareImage(chip,
                new Segment(0, Arrays.copyOfRange(image, 0, bootEnd)),
                new Segment(PARTITIONS, Arrays.copyOfRange(image, PARTITIONS, PARTITIONS + 0x1000)),
                new Segment(0xe000, Arrays.copyOfRange(image, 0xe000, APPLICATION)),
                new Segment(APPLICATION, Arrays.copyOfRange(image, APPLICATION, appEnd)));
    }

    private static int applicationLimit(byte[] image) throws IOException {
        int appLimit = 0;
        int position = PARTITIONS;
        for (; position < PARTITIONS + 0xc00; position += 32) {
            int magic = u16(image, position);
            if (magic == 0xffff || magic == 0xebeb) break;
            int offset = i32(image, position + 4);
            int size = i32(image, position + 8);
            if (magic != 0x50aa || offset < 0x9000 || size <= 0 || (offset & 0xfff) != 0
                    || (long) offset + size > MAX_SIZE) {
                throw new IOException("固件分区表无效或超出 4 MB");
            }
            if (u8(image, position + 2) == 0 && offset == APPLICATION) appLimit = offset + size;
        }
        if (appLimit == 0) throw new IOException("分区表缺少地址为 0x10000 的应用分区");
        if (u16(image, position) == 0xebeb) {
            byte[] digest = digest("MD5", image, PARTITIONS, position - PARTITIONS);
            if (!Arrays.equals(digest, Arrays.copyOfRange(image, position + 16, position + 32))) {
                throw new IOException("固件分区表校验失败");
            }
        }
        return appLimit;
    }

    private static int verifyEspImage(byte[] image, int start, int limit) throws IOException {
        if (limit - start < 24) throw new IOException("固件镜像不完整");
        int segments = u8(image, start + 1);
        if (segments < 1 || segments > 16) throw new IOException("固件镜像段数无效");
        int hashFlag = u8(image, start + 23);
        if (hashFlag > 1) throw new IOException("固件镜像哈希标记无效");
        int position = start + 24;
        int checksum = 0xef;
        for (int i = 0; i < segments; i++) {
            if (limit - position < 8) throw new IOException("固件镜像不完整");
            int length = i32(image, position + 4);
            position += 8;
            if (length < 0 || length > limit - position) throw new IOException("固件镜像段长度无效");
            for (int end = position + length; position < end; position++) checksum ^= u8(image, position);
        }
        int checksumPosition = position | 15;
        if (checksumPosition >= limit || checksum != u8(image, checksumPosition)) {
            throw new IOException("固件镜像校验失败");
        }
        int end = checksumPosition + 1;
        if (hashFlag == 1) {
            if (limit - end < 32 || !Arrays.equals(digest("SHA-256", image, start, end - start),
                    Arrays.copyOfRange(image, end, end + 32))) {
                throw new IOException("固件镜像 SHA-256 校验失败");
            }
            end += 32;
        }
        return end;
    }

    private static byte[] readImage(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > MAX_SIZE) throw new IOException("合并固件文件最大为 4 MB");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    static byte[] digest(String algorithm, byte[] data, int offset, int length) {
        try {
            MessageDigest digest = MessageDigest.getInstance(algorithm);
            digest.update(data, offset, length);
            return digest.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static int u8(byte[] data, int offset) {
        return data[offset] & 0xff;
    }

    static int u16(byte[] data, int offset) {
        return u8(data, offset) | (u8(data, offset + 1) << 8);
    }

    static int i32(byte[] data, int offset) {
        return u16(data, offset) | (u16(data, offset + 2) << 16);
    }
}
