package com.github.somprasongd.edc.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import static org.junit.Assert.*;

public class FrameParserTest {

    private static final byte[] ACK = {0x06};

    private final List<byte[]> frames = new ArrayList<byte[]>();
    private int acks;
    private long now;

    private final FrameParser parser = new FrameParser(new FrameParser.Listener() {
        @Override
        public void onAck() {
            acks++;
        }

        @Override
        public void onFrame(byte[] frame) {
            frames.add(frame);
        }
    });

    /**
     * สร้าง response ของรายการยกเลิก ที่มี field เดียว
     */
    static byte[] response(String fieldType, byte... data) {
        byte[] header = "000000000011260000".getBytes();
        header[17] = 0x1C;
        int length = header.length + 4 + data.length + 1;
        byte[] frame = new byte[length + 5];
        frame[0] = 0x02;
        frame[1] = bcd(length / 100);
        frame[2] = bcd(length % 100);
        System.arraycopy(header, 0, frame, 3, header.length);
        int i = 3 + header.length;
        frame[i++] = (byte) fieldType.charAt(0);
        frame[i++] = (byte) fieldType.charAt(1);
        frame[i++] = bcd(data.length / 100);
        frame[i++] = bcd(data.length % 100);
        System.arraycopy(data, 0, frame, i, data.length);
        i += data.length;
        frame[i++] = 0x1C;
        frame[i++] = 0x03;
        for (int j = 0; j < i; j++) {
            frame[i] ^= frame[j];
        }
        return frame;
    }

    private static byte bcd(int value) {
        return (byte) (value / 10 << 4 | value % 10);
    }

    static byte[] concat(byte[]... parts) {
        int size = 0;
        for (byte[] part : parts) {
            size += part.length;
        }
        byte[] all = new byte[size];
        int i = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, all, i, part.length);
            i += part.length;
        }
        return all;
    }

    private void feed(byte... data) {
        for (byte b : data) {
            parser.accept(b, now);
        }
    }

    private void assertFrames(byte[]... expected) {
        assertEquals(expected.length, frames.size());
        for (int i = 0; i < expected.length; i++) {
            assertArrayEquals(expected[i], frames.get(i));
        }
    }

    @Test
    public void testAcceptsMessagesBuiltForRequests() {
        // ข้อความที่ใช้กับเครื่อง EDC จริง ใช้กติกา LENGTH/LRC เดียวกัน
        byte[] message = HexConverter.hexWithSpaceToBytes(POSMessageGenerator.getVoidText("100098"));
        feed(message);
        assertFrames(message);
    }

    @Test
    public void testAckThenResponse() {
        byte[] message = response("65", "100098".getBytes());
        feed(ACK);
        assertEquals(1, acks);
        // ACK กับ response ติดกัน
        feed(concat(ACK, message));
        assertEquals(2, acks);
        assertFrames(message);
    }

    @Test
    public void test06InsideMessageIsNotAck() {
        // LENGTH ของ field 65 คือ 00 06
        feed(response("65", "100098".getBytes()));
        assertEquals(0, acks);
    }

    @Test
    public void testConsecutiveMessages() {
        byte[] first = response("65", "100098".getBytes());
        byte[] second = response("65", "100099".getBytes());
        feed(concat(first, second));
        assertFrames(first, second);
    }

    @Test
    public void testControlBytesInsideData() {
        byte[] message = response("02", new byte[]{0x02, 0x03, 0x06, 0x0A, (byte) 0xFF});
        feed(message);
        assertFrames(message);
        assertEquals(0, acks);
    }

    @Test
    public void testLrcIsNewLine() {
        byte[] message = null;
        for (int i = 0; i < 256; i++) {
            message = response("02", (byte) i);
            if (message[message.length - 1] == '\n') {
                break;
            }
        }
        assertEquals('\n', message[message.length - 1]);
        feed(message);
        assertFrames(message);
    }

    @Test
    public void testLongerThanOldBuffer() {
        byte[] data = new byte[1500];
        Arrays.fill(data, (byte) 'A');
        byte[] message = response("02", data);
        feed(message);
        assertFrames(message);
    }

    @Test
    public void testRejectsWrongLrcThenAcceptsResend() {
        byte[] message = response("65", "100098".getBytes());
        byte[] corrupt = message.clone();
        corrupt[26] ^= 1;
        feed(corrupt);
        assertFrames();
        feed(message);
        assertFrames(message);
    }

    @Test
    public void testRejectsWrongEtxEvenWhenLrcMatches() {
        byte[] corrupt = response("65", "100098".getBytes());
        corrupt[corrupt.length - 2] ^= 1;
        corrupt[corrupt.length - 1] ^= 1;
        feed(corrupt);
        assertFrames();
    }

    @Test
    public void testRejectsNonBcdLength() {
        byte[] message = response("65", "100098".getBytes());
        feed((byte) 0x02, (byte) 0x0A);
        feed(message);
        assertFrames(message);
    }

    @Test
    public void testIncompleteMessageIsDroppedAfterGap() {
        byte[] message = response("65", "100098".getBytes());
        feed(Arrays.copyOf(message, 20));
        now += TimeUnit.MILLISECONDS.toNanos(FrameParser.MAX_GAP_MILLIS) + 1;
        feed(message);
        assertFrames(message);
    }
}
