package amap.trafficlight.flasher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

final class EspRom {
    private static final int SYNC = 0x08;
    private static final int READ_REG = 0x0a;
    private static final int WRITE_REG = 0x09;
    private static final int SPI_SET_PARAMS = 0x0b;
    private static final int SPI_ATTACH = 0x0d;
    private static final int GET_SECURITY_INFO = 0x14;
    private static final int FLASH_BEGIN = 0x02;
    private static final int FLASH_DATA = 0x03;
    private static final int FLASH_MD5 = 0x13;
    private static final int BLOCK = 1024;
    private static final int TIMEOUT = 3000;

    interface Serial {
        void write(byte[] bytes, int timeout) throws IOException;
        int read(byte[] bytes, int timeout) throws IOException;
    }

    interface Progress {
        void update(String status, int percent);
    }

    private final Serial serial;
    private final byte[] input = new byte[1024];
    private int cursor;
    private int end;
    private boolean inFrame;

    EspRom(Serial serial) {
        this.serial = serial;
    }

    private FirmwareImage.Chip connect() throws IOException {
        sync();
        byte[] security = command(GET_SECURITY_INFO, new byte[0], 0, 20, TIMEOUT).data;
        FirmwareImage.Chip connected = FirmwareImage.Chip.fromId(FirmwareImage.i32(security, 12));
        if ((FirmwareImage.i32(security, 0) & 5) != 0
                || (Integer.bitCount(FirmwareImage.u8(security, 4)) & 1) != 0) {
            throw new IOException("设备已启用安全启动、加密或安全下载，无法使用此固件烧录方式");
        }
        return connected;
    }

    String inspect() throws IOException {
        FirmwareImage.Chip chip = connect();
        command(SPI_ATTACH, words(0, 0), 0, 0, TIMEOUT);
        int flashSize = readFlashSize();
        return "检测到 " + chip.label + " · " + (flashSize / (1024 * 1024)) + " MB Flash";
    }

    void flash(FirmwareImage image, Progress progress) throws IOException {
        progress.update("正在连接 ESP32 下载模式…", 0);
        FirmwareImage.Chip connected = connect();
        if (connected != image.chip) {
            throw new IOException("实际设备为 " + connected.label + "，请选择对应固件");
        }
        command(SPI_ATTACH, words(0, 0), 0, 0, TIMEOUT);
        int flashSize = readFlashSize();
        command(SPI_SET_PARAMS, words(0, flashSize, 0x10000, 0x1000, 256, 0xffff),
                0, 0, TIMEOUT);

        int written = 0;
        int percent = 0;
        for (FirmwareImage.Segment segment : image.segments) {
            int blocks = (segment.data.length + BLOCK - 1) / BLOCK;
            String address = String.format(Locale.ROOT, "0x%05X", segment.address);
            progress.update("正在准备写入 " + address + "…", percent);
            command(FLASH_BEGIN, words(segment.data.length, blocks, BLOCK, segment.address, 0),
                    0, 0, 90000);
            for (int sequence = 0; sequence < blocks; sequence++) {
                int offset = sequence * BLOCK;
                int length = Math.min(BLOCK, segment.data.length - offset);
                writeBlock(segment.data, offset, length, sequence);
                written += length;
                int nextPercent = written * 100 / image.bytes;
                if (nextPercent != percent) {
                    percent = nextPercent;
                    progress.update("正在写入 " + address + "…", Math.min(percent, 99));
                }
            }
            progress.update("正在校验 " + address + "…", Math.min(percent, 99));
            verify(segment, address);
        }
        progress.update("烧录成功，Flash 校验通过。请松开 BOOT 后按一下 RESET。", 100);
    }

    private void sync() throws IOException {
        byte[] payload = new byte[36];
        Arrays.fill(payload, (byte) 0x55);
        payload[0] = 7;
        payload[1] = 7;
        payload[2] = 0x12;
        payload[3] = 0x20;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                command(SYNC, payload, 0, 0, 700);
                return;
            } catch (NoResponse e) {
                if (attempt == 2) {
                    throw new IOException("未收到 ESP32 响应。请按住 BOOT，按一下 RESET，再松开 BOOT 后重试。", e);
                }
            }
        }
    }

    // ESP32-C3 ROM loader SPI peripheral registers.
    private int readFlashSize() throws IOException {
        int base = 0x60002000;
        int user = readRegister(base + 0x18);
        int user2 = readRegister(base + 0x20);
        int misoLength = readRegister(base + 0x28);
        int id;
        try {
            writeRegister(base + 0x28, 23);
            writeRegister(base + 0x18, (1 << 31) | (1 << 28));
            writeRegister(base + 0x20, (7 << 28) | 0x9f);
            writeRegister(base + 0x58, 0);
            writeRegister(base, 1 << 18);
            for (int i = 0; (readRegister(base) & (1 << 18)) != 0; i++) {
                if (i == 9) throw new IOException("读取 Flash 型号超时");
            }
            id = readRegister(base + 0x58);
        } finally {
            writeRegister(base + 0x18, user);
            writeRegister(base + 0x20, user2);
            writeRegister(base + 0x28, misoLength);
        }
        int capacityCode = (id >>> 16) & 0xff;
        int manufacturer = id & 0xff;
        if (manufacturer == 0 || manufacturer == 0xff || capacityCode < 0x16 || capacityCode > 0x19) {
            throw new IOException("无法确认 Flash 容量，烧录需要至少 4 MB Flash（JEDEC ID "
                    + String.format(Locale.ROOT, "%06X", id & 0xffffff) + "）");
        }
        return 1 << capacityCode;
    }

    private int readRegister(int address) throws IOException {
        return command(READ_REG, words(address), 0, 0, TIMEOUT).value;
    }

    private void writeRegister(int address, int value) throws IOException {
        command(WRITE_REG, words(address, value, -1, 0), 0, 0, TIMEOUT);
    }

    private void writeBlock(byte[] data, int offset, int length, int sequence) throws IOException {
        byte[] payload = new byte[16 + BLOCK];
        ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN).putInt(BLOCK).putInt(sequence);
        System.arraycopy(data, offset, payload, 16, length);
        Arrays.fill(payload, 16 + length, payload.length, (byte) 0xff);
        int checksum = 0xef;
        for (int i = 16; i < payload.length; i++) checksum ^= FirmwareImage.u8(payload, i);
        // A lost acknowledgement leaves the ROM's write position uncertain. Restart the whole job.
        command(FLASH_DATA, payload, checksum, 0, TIMEOUT);
    }

    private void verify(FirmwareImage.Segment segment, String address) throws IOException {
        byte[] response = command(FLASH_MD5, words(segment.address, segment.data.length, 0, 0),
                0, 32, 30000).data;
        byte[] digest = FirmwareImage.digest("MD5", segment.data, 0, segment.data.length);
        StringBuilder expected = new StringBuilder(32);
        for (byte value : digest) expected.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        if (!expected.toString().equalsIgnoreCase(new String(response, StandardCharsets.US_ASCII))) {
            throw new IOException("Flash 校验失败（" + address + "）");
        }
    }

    private Reply command(int op, byte[] payload, int checksum, int dataSize, int timeout)
            throws IOException {
        ByteBuffer request = ByteBuffer.allocate(8 + payload.length).order(ByteOrder.LITTLE_ENDIAN);
        request.put((byte) 0).put((byte) op).putShort((short) payload.length).putInt(checksum).put(payload);
        serial.write(encode(request.array()), TIMEOUT);
        long deadline = now() + timeout;
        while (true) {
            byte[] packet = readFrame(deadline);
            if (packet.length < 8 || packet[0] != 1 || FirmwareImage.u8(packet, 1) != op) continue;
            int length = FirmwareImage.u16(packet, 2);
            if (length < 2 || packet.length != 8 + length) continue;
            int status = 8 + (length >= dataSize + 2 ? dataSize : 0);
            if (packet[status] != 0) {
                throw new IOException(String.format(Locale.ROOT, "ESP32 指令 0x%02X 失败（状态 0x%02X / 0x%02X）",
                        op, FirmwareImage.u8(packet, status), FirmwareImage.u8(packet, status + 1)));
            }
            if (length < dataSize + 2) throw new IOException("ESP32 返回的数据长度不足");
            return new Reply(FirmwareImage.i32(packet, 4), Arrays.copyOfRange(packet, 8, 8 + dataSize));
        }
    }

    private byte[] readFrame(long deadline) throws IOException {
        ByteArrayOutputStream packet = new ByteArrayOutputStream();
        boolean escaped = false;
        while (true) {
            int value = readByte(deadline);
            if (value == 0xc0) {
                if (inFrame && !escaped && packet.size() != 0) return packet.toByteArray();
                inFrame = true;
                packet.reset();
                escaped = false;
            } else if (inFrame) {
                if ((escaped && value != 0xdc && value != 0xdd) || packet.size() >= 256) {
                    inFrame = false;
                    packet.reset();
                    escaped = false;
                } else if (escaped) {
                    packet.write(value == 0xdc ? 0xc0 : 0xdb);
                    escaped = false;
                } else if (value == 0xdb) {
                    escaped = true;
                } else {
                    packet.write(value);
                }
            }
        }
    }

    private int readByte(long deadline) throws IOException {
        while (cursor == end) {
            long remaining = deadline - now();
            if (remaining <= 0) throw new NoResponse();
            end = serial.read(input, (int) Math.min(remaining, 1000));
            cursor = 0;
        }
        return FirmwareImage.u8(input, cursor++);
    }

    private static long now() {
        return System.nanoTime() / 1000000;
    }

    private static byte[] encode(byte[] raw) {
        ByteArrayOutputStream packet = new ByteArrayOutputStream(raw.length + 2);
        packet.write(0xc0);
        for (byte value : raw) {
            int unsigned = value & 0xff;
            if (unsigned == 0xc0 || unsigned == 0xdb) {
                packet.write(0xdb);
                packet.write(unsigned == 0xc0 ? 0xdc : 0xdd);
            } else {
                packet.write(unsigned);
            }
        }
        packet.write(0xc0);
        return packet.toByteArray();
    }

    private static byte[] words(int... values) {
        ByteBuffer buffer = ByteBuffer.allocate(values.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int value : values) buffer.putInt(value);
        return buffer.array();
    }

    private static final class Reply {
        final int value;
        final byte[] data;

        Reply(int value, byte[] data) {
            this.value = value;
            this.data = data;
        }
    }

    private static final class NoResponse extends IOException {
        NoResponse() {
            super("ESP32 响应超时，请检查 USB 连接和下载模式");
        }
    }
}
