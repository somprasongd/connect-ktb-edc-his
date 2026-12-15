package com.github.somprasongd.edc.util;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * แยกข้อมูลที่ได้รับจาก EDC ออกเป็น ACK และข้อความ โดยรับทีละ byte
 * จึงไม่ขึ้นกับว่าข้อมูลมาถึงเป็นกี่ส่วน
 *
 * <pre>STX (02h) + LENGTH (2 bytes, BCD) + MESSAGE DATA + ETX (03h) + LRC</pre>
 *
 * ไม่ thread-safe: ต้องเรียกจาก thread ที่รับ event ของ serial port เท่านั้น
 */
class FrameParser {

    interface Listener {

        void onAck();

        /**
         * @param frame ข้อความตั้งแต่ STX ถึง LRC ที่ตรวจ ETX และ LRC แล้ว
         */
        void onFrame(byte[] frame);
    }

    static final byte STX = 0x02;
    static final byte ETX = 0x03;
    static final byte ACK = 0x06;

    /**
     * ที่ 9600 baud แต่ละ byte ห่างกันราว 1 ms ถ้าเงียบนานกว่านี้กลางข้อความ
     * ถือว่าส่วนที่เหลือหายไป byte ถัดไปคือข้อความใหม่
     */
    static final long MAX_GAP_MILLIS = 1000;

    private static final Logger LOG = Logger.getLogger(FrameParser.class.getName());

    private static final int HEADER_SIZE = 3; // STX + LENGTH
    private static final int TRAILER_SIZE = 2; // ETX + LRC

    private final Listener listener;
    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    private int lengthHighByte;
    private int frameSize;
    private long lastByteNanos;

    FrameParser(Listener listener) {
        this.listener = listener;
    }

    void accept(byte data) {
        accept(data, System.nanoTime());
    }

    void accept(byte data, long nowNanos) {
        if (buffer.size() > 0 && nowNanos - lastByteNanos > TimeUnit.MILLISECONDS.toNanos(MAX_GAP_MILLIS)) {
            discard("incomplete message");
        }
        lastByteNanos = nowNanos;

        if (buffer.size() == 0) {
            // นอกข้อความสนใจเฉพาะ ACK กับ STX
            if (data == ACK) {
                listener.onAck();
            } else if (data == STX) {
                buffer.write(data);
            }
            return;
        }

        buffer.write(data);
        if (buffer.size() <= HEADER_SIZE) {
            acceptLength(data);
        } else if (buffer.size() == frameSize) {
            completeFrame();
        }
    }

    private void acceptLength(byte data) {
        int high = (data & 0xF0) >>> 4;
        int low = data & 0x0F;
        if (high > 9 || low > 9) {
            discard("LENGTH is not BCD");
            return;
        }
        int value = high * 10 + low;
        if (buffer.size() < HEADER_SIZE) {
            lengthHighByte = value;
        } else {
            frameSize = HEADER_SIZE + lengthHighByte * 100 + value + TRAILER_SIZE;
        }
    }

    private void completeFrame() {
        byte[] frame = buffer.toByteArray();
        if (frame[frame.length - 2] != ETX) {
            discard("ETX not found at the position given by LENGTH");
            return;
        }
        byte lrc = 0;
        for (int i = 0; i < frame.length - 1; i++) {
            lrc ^= frame[i];
        }
        if (frame[frame.length - 1] != lrc) {
            discard(String.format("LRC is %02X but expected %02X", frame[frame.length - 1], lrc));
            return;
        }
        buffer.reset();
        listener.onFrame(frame);
    }

    // ไม่ log ข้อมูลในข้อความ เพราะมีเลขบัตร
    private void discard(String reason) {
        LOG.log(Level.WARNING, "Discarded {0} bytes from EDC without ACK: {1}", new Object[]{buffer.size(), reason});
        buffer.reset();
    }
}
