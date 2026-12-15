package com.github.somprasongd.edc.util;

import gnu.io.SerialPort;
import gnu.io.SerialPortEvent;
import gnu.io.SerialPortEventListener;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * พอร์ตจำลองสำหรับ test ไม่ต้องใช้ native library ของ RXTX หรือเครื่อง EDC
 */
class FakeSerialPort extends SerialPort {

    private final ConcurrentLinkedQueue<Integer> incoming = new ConcurrentLinkedQueue<Integer>();
    private final ByteArrayOutputStream written = new ByteArrayOutputStream();
    private SerialPortEventListener listener;

    /**
     * จำลองข้อมูลจาก EDC ที่มาถึงใน event เดียว
     */
    void receive(byte... chunk) {
        for (byte b : chunk) {
            incoming.add(b & 0xFF);
        }
        listener.serialEvent(new SerialPortEvent(this, SerialPortEvent.DATA_AVAILABLE, false, true));
    }

    /**
     * ทุก byte ที่ POS เขียนลงพอร์ต
     */
    byte[] written() {
        return written.toByteArray();
    }

    @Override
    public InputStream getInputStream() {
        return new InputStream() {
            @Override
            public int read() {
                // RXTX คืน -1 เมื่อ buffer ว่าง
                Integer data = incoming.poll();
                return data == null ? -1 : data;
            }
        };
    }

    @Override
    public OutputStream getOutputStream() {
        return written;
    }

    @Override
    public void addEventListener(SerialPortEventListener listener) {
        this.listener = listener;
    }

    @Override
    public void close() {
        // super.close() เรียก native library
    }

    // ---- ไม่ได้ใช้ใน test ----

    @Override
    public void setSerialPortParams(int a, int b, int c, int d) {
    }

    @Override
    public int getBaudRate() {
        return 0;
    }

    @Override
    public int getDataBits() {
        return 0;
    }

    @Override
    public int getStopBits() {
        return 0;
    }

    @Override
    public int getParity() {
        return 0;
    }

    @Override
    public void setFlowControlMode(int a) {
    }

    @Override
    public int getFlowControlMode() {
        return 0;
    }

    @Override
    public boolean isDTR() {
        return false;
    }

    @Override
    public void setDTR(boolean a) {
    }

    @Override
    public void setRTS(boolean a) {
    }

    @Override
    public boolean isCTS() {
        return false;
    }

    @Override
    public boolean isDSR() {
        return false;
    }

    @Override
    public boolean isCD() {
        return false;
    }

    @Override
    public boolean isRI() {
        return false;
    }

    @Override
    public boolean isRTS() {
        return false;
    }

    @Override
    public void sendBreak(int a) {
    }

    @Override
    public void removeEventListener() {
    }

    @Override
    public void notifyOnDataAvailable(boolean a) {
    }

    @Override
    public void notifyOnOutputEmpty(boolean a) {
    }

    @Override
    public void notifyOnCTS(boolean a) {
    }

    @Override
    public void notifyOnDSR(boolean a) {
    }

    @Override
    public void notifyOnRingIndicator(boolean a) {
    }

    @Override
    public void notifyOnCarrierDetect(boolean a) {
    }

    @Override
    public void notifyOnOverrunError(boolean a) {
    }

    @Override
    public void notifyOnParityError(boolean a) {
    }

    @Override
    public void notifyOnFramingError(boolean a) {
    }

    @Override
    public void notifyOnBreakInterrupt(boolean a) {
    }

    @Override
    public byte getParityErrorChar() {
        return 0;
    }

    @Override
    public boolean setParityErrorChar(byte a) {
        return false;
    }

    @Override
    public byte getEndOfInputChar() {
        return 0;
    }

    @Override
    public boolean setEndOfInputChar(byte a) {
        return false;
    }

    @Override
    public boolean setUARTType(String a, boolean b) {
        return false;
    }

    @Override
    public String getUARTType() {
        return null;
    }

    @Override
    public boolean setBaudBase(int a) {
        return false;
    }

    @Override
    public int getBaudBase() {
        return 0;
    }

    @Override
    public boolean setDivisor(int a) {
        return false;
    }

    @Override
    public int getDivisor() {
        return 0;
    }

    @Override
    public boolean setLowLatency() {
        return false;
    }

    @Override
    public boolean getLowLatency() {
        return false;
    }

    @Override
    public boolean setCallOutHangup(boolean a) {
        return false;
    }

    @Override
    public boolean getCallOutHangup() {
        return false;
    }

    @Override
    public void enableReceiveFraming(int a) {
    }

    @Override
    public void disableReceiveFraming() {
    }

    @Override
    public boolean isReceiveFramingEnabled() {
        return false;
    }

    @Override
    public int getReceiveFramingByte() {
        return 0;
    }

    @Override
    public void disableReceiveTimeout() {
    }

    @Override
    public void enableReceiveTimeout(int a) {
    }

    @Override
    public boolean isReceiveTimeoutEnabled() {
        return false;
    }

    @Override
    public int getReceiveTimeout() {
        return 0;
    }

    @Override
    public void enableReceiveThreshold(int a) {
    }

    @Override
    public void disableReceiveThreshold() {
    }

    @Override
    public int getReceiveThreshold() {
        return 0;
    }

    @Override
    public boolean isReceiveThresholdEnabled() {
        return false;
    }

    @Override
    public void setInputBufferSize(int a) {
    }

    @Override
    public int getInputBufferSize() {
        return 0;
    }

    @Override
    public void setOutputBufferSize(int a) {
    }

    @Override
    public int getOutputBufferSize() {
        return 0;
    }
}
