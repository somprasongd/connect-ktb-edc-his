package com.github.somprasongd.edc.util;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * ทดสอบ EDCConnect ตั้งแต่ event ของพอร์ตจนถึง observer ด้วยพอร์ตจำลอง
 */
public class EDCConnectSerialTest {

    private static final byte[] ACK = {0x06};
    private static final byte[] RESPONSE = FrameParserTest.response("65", "100098".getBytes());
    private static final byte[] REQUEST
            = HexConverter.hexWithSpaceToBytes(POSMessageGenerator.getVoidText("100098"));
    private static final long TIMEOUT = 200;

    private final FakeSerialPort port = new FakeSerialPort();
    private final EDCConnect edc = new EDCConnect();
    private final BlockingQueue<Map<?, ?>> notified = new LinkedBlockingQueue<Map<?, ?>>();

    @Before
    public void setUp() throws Exception {
        edc.setAckTimeoutMillis(TIMEOUT);
        edc.addNotifyObserver((source, message) -> notified.add((Map<?, ?>) message));
        edc.open(port);
    }

    @After
    public void tearDown() {
        edc.close();
    }

    private void assertWritten(byte[]... expected) {
        assertArrayEquals(FrameParserTest.concat(expected), port.written());
    }

    private void waitForRequests(int count) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (port.written().length < count * REQUEST.length && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
    }

    private void assertNothingMoreHappens() throws Exception {
        assertNull(notified.poll(TIMEOUT * 4, TimeUnit.MILLISECONDS));
    }

    @SuppressWarnings("unchecked")
    private void assertInvoiceReceived() {
        assertEquals(1, notified.size());
        Map<?, ?> message = notified.remove();
        assertEquals("00", message.get("reponse_code"));
        assertEquals("100098", POSMessageGenerator.getFieldData(
                (List<LinkedHashMap<String, String>>) message.get("datas"), "65"));
    }

    @Test
    public void testResponseSplitAtEveryPosition() {
        for (int i = 1; i < RESPONSE.length; i++) {
            int acksBefore = port.written().length;
            port.receive(Arrays.copyOf(RESPONSE, i));
            assertEquals("ต้องไม่ ACK ก่อนได้ครบ", acksBefore, port.written().length);
            port.receive(Arrays.copyOfRange(RESPONSE, i, RESPONSE.length));
            assertEquals(acksBefore + 1, port.written().length);
            assertInvoiceReceived();
        }
    }

    @Test
    public void testAckAndResponseInOneEvent() {
        port.receive(FrameParserTest.concat(ACK, RESPONSE));
        assertWritten(ACK);
        assertInvoiceReceived();
    }

    @Test
    public void testCorruptResponseIsNotAcknowledged() {
        byte[] corrupt = RESPONSE.clone();
        corrupt[26] ^= 1;
        port.receive(corrupt);
        assertWritten();
        assertTrue(notified.isEmpty());
        // EDC ส่งซ้ำ
        port.receive(RESPONSE);
        assertWritten(ACK);
        assertInvoiceReceived();
    }

    @Test
    public void testAckOnFirstAttempt() throws Exception {
        edc.sendVoidMsg("100098");
        port.receive(ACK);
        assertNothingMoreHappens();
        assertWritten(REQUEST);
    }

    @Test
    public void testAckOnSecondAttempt() throws Exception {
        edc.sendVoidMsg("100098");
        waitForRequests(2);
        port.receive(ACK);
        assertNothingMoreHappens();
        assertWritten(REQUEST, REQUEST);
    }

    @Test
    public void testAckOnThirdAttempt() throws Exception {
        edc.sendVoidMsg("100098");
        waitForRequests(3);
        port.receive(ACK);
        assertNothingMoreHappens();
        assertWritten(REQUEST, REQUEST, REQUEST);
    }

    @Test
    public void testNoAckNotifiesErrorOnceAfterThreeAttempts() throws Exception {
        edc.sendVoidMsg("100098");
        Map<?, ?> message = notified.poll(5, TimeUnit.SECONDS);
        assertNotNull(message);
        assertEquals(EDCConnect.ERROR_NO_ACK, message.get("error"));
        assertNothingMoreHappens();
        assertWritten(REQUEST, REQUEST, REQUEST);
    }

    @Test
    public void testResponseWithoutAckStopsResending() throws Exception {
        edc.sendVoidMsg("100098");
        port.receive(RESPONSE);
        assertInvoiceReceived();
        assertNothingMoreHappens();
        assertWritten(REQUEST, ACK);
    }

    @Test
    public void testSingleAttemptDoesNotResend() throws Exception {
        edc.setMaxSendAttempts(1);
        edc.sendVoidMsg("100098");
        assertNotNull(notified.poll(5, TimeUnit.SECONDS));
        assertNothingMoreHappens();
        assertWritten(REQUEST);
    }

    @Test
    public void testCloseStopsResending() throws Exception {
        edc.sendVoidMsg("100098");
        edc.close();
        assertNothingMoreHappens();
        assertWritten(REQUEST);
    }

    @Test
    public void testAckSentByCallerIsNotRetried() throws Exception {
        edc.sendData("06");
        assertNothingMoreHappens();
        assertWritten(ACK);
    }
}
