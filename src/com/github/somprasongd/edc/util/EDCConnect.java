/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package com.github.somprasongd.edc.util;

import gnu.io.CommPort;
import gnu.io.CommPortIdentifier;
import gnu.io.SerialPort;
import gnu.io.SerialPortEvent;
import gnu.io.SerialPortEventListener;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Observable;
import java.util.Observer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 *
 * @author sompr
 */
public class EDCConnect implements Observer {

    private static final Logger LOG = Logger.getLogger(EDCConnect.class.getName());

    /**
     * เวลาที่รอ ACK จาก EDC ต่อการส่ง 1 รอบ (spec ไม่ได้กำหนดค่า)
     */
    public static final long DEFAULT_ACK_TIMEOUT_MILLIS = 3000;

    /**
     * จำนวนรอบสูงสุดที่ส่ง request เดิม รวมรอบแรก ตาม spec
     */
    public static final int DEFAULT_MAX_SEND_ATTEMPTS = 3;

    /**
     * ค่าของ key "error" ที่ notify observer เมื่อส่งครบทุกรอบแล้วไม่ได้ ACK
     */
    public static final String ERROR_NO_ACK = "No acknowledge from EDC";

    private final OReaderAgency oReaderAgency = new OReaderAgency();
    private final ONotifyAgency oNotifyAgency = new ONotifyAgency();

    private final RequestSender requestSender = new RequestSender(new RequestSender.Transport() {
        @Override
        public void write(byte[] data) {
            EDCConnect.this.write(data);
        }

        @Override
        public void onNoAck() {
            LinkedHashMap<String, Object> error = new LinkedHashMap<String, Object>();
            error.put("error", ERROR_NO_ACK);
            oNotifyAgency.sendEDCMessage(error);
        }
    });
    private final Object writeLock = new Object();

    public EDCConnect() {
        oReaderAgency.addObserver(this);
    }

    private volatile SerialPort serialPort;

    /**
     * @param millis เวลาที่รอ ACK ต่อการส่ง 1 รอบ
     */
    public void setAckTimeoutMillis(long millis) {
        if (millis <= 0) {
            throw new IllegalArgumentException("ACK timeout must be positive");
        }
        requestSender.setAckTimeoutMillis(millis);
    }

    /**
     * @param attempts จำนวนรอบที่ส่ง request เดิม รวมรอบแรก (1 = ไม่ส่งซ้ำ)
     */
    public void setMaxSendAttempts(int attempts) {
        if (attempts < 1) {
            throw new IllegalArgumentException("Send attempts must be at least 1");
        }
        requestSender.setMaxAttempts(attempts);
    }

    public void connect(String portName) throws Exception {
        CommPortIdentifier portIdentifier = CommPortIdentifier.getPortIdentifier(portName);
        if (portIdentifier.isCurrentlyOwned()) {
            throw new Exception("Error: Port is currently in use.");
        }

        CommPort commPort = portIdentifier.open(this.getClass().getName(), 2000);

        if (!(commPort instanceof SerialPort)) {
            throw new Exception("Error: Use serial ports only.");
        }
        this.close();
        open((SerialPort) commPort);
    }

    // แยกจาก connect เพื่อให้ test ด้วยพอร์ตจำลองได้
    void open(SerialPort port) throws Exception {
        serialPort = port;
        // Doc V 1.10 page 8
        serialPort.setSerialPortParams(9600, SerialPort.DATABITS_8, SerialPort.STOPBITS_1, SerialPort.PARITY_NONE);

        InputStream in = serialPort.getInputStream();

        serialPort.addEventListener(new SerialReader(in));
        serialPort.notifyOnDataAvailable(true);
    }

    public void close() {
        requestSender.cancel();
        if (serialPort != null) {
            serialPort.close();
        }
    }

    /**
     * ส่งข้อความไปยัง EDC แล้วคืนทันทีโดยไม่รอ ACK ถ้าเป็น request (ขึ้นต้นด้วย STX)
     * และไม่ได้ ACK จะส่งซ้ำเอง เมื่อครบทุกรอบแล้วยังไม่ได้ ACK จะ notify observer
     * ด้วย {error: {@link #ERROR_NO_ACK}} จาก thread อื่น
     *
     * @param hexString Example 02 00 29 30 30 30 30 30 30 30 30 30 30 31 30 32
     * 36 30 30 30 1C 36 35 00 06 31 30 30 30 39 38 1C 03 18
     */
    public void sendData(String hexString) {
        // POSMessageGenerator คืน null เมื่อข้อมูลไม่ถูกต้อง (tx code ผิด, invoice ว่าง, ข้อมูลยาวเกิน spec)
        if (hexString == null || hexString.trim().isEmpty()) {
            throw new IllegalArgumentException("Invalid message: cannot generate POS message from the given data");
        }
        if (serialPort == null) {
            throw new IllegalStateException("EDC is not connected");
        }
        byte[] bs = HexConverter.hexWithSpaceToBytes(hexString);
        if (bs[0] == FrameParser.STX) {
            requestSender.send(bs);
        } else {
            write(bs);
        }
    }

    private void write(byte[] bs) {
        try {
            OutputStream out = serialPort.getOutputStream();
            // ไม่ให้ ACK แทรกกลาง request ที่กำลังส่งซ้ำ
            synchronized (writeLock) {
                out.write(bs);
            }
            out.flush();
            out.close();
        } catch (IOException ex) {
            LOG.log(Level.SEVERE, ex.getMessage(), ex);
        }
    }

    public void addNotifyObserver(Observer observer) {
        oNotifyAgency.addObserver(observer);
    }

    @Override
    public void update(Observable o, Object edcMsg) {
        String hexString = (String) edcMsg;
        LOG.log(Level.INFO, "Retrieved: {0}", hexString);
        // Send Acknowledge (06 Hex) back to EDC
        sendData("06");
        LinkedHashMap<String, Object> reponseMessageObject = POSMessageGenerator.getReponseMessageObject(hexString);
        oNotifyAgency.sendEDCMessage(reponseMessageObject);
    }

    public void sendSaleMsg(String txCode, double amount,
            String ownerCardNo, String childCardNo, String foreignerCardNo) {
        String saleText = POSMessageGenerator.getSaleText(txCode, amount, ownerCardNo, childCardNo, foreignerCardNo);
        this.sendData(saleText);
    }

    public void sendSaleMsgUC(String txCode,
            double totalAmount,
            double privilegeAmount,
            double paidAmount,
            String ownerCardNo,
            String visitNumber) {
        String saleText = POSMessageGenerator.getSaleTextUC(txCode, totalAmount, privilegeAmount, paidAmount, ownerCardNo, visitNumber);
        this.sendData(saleText);
    }

    public void sendVoidMsg(String invoiceNumber) {
        String saleText = POSMessageGenerator.getVoidText(invoiceNumber);
        this.sendData(saleText);
    }

    public void sendRePrintMsg(String invoiceNumber) {
        String saleText = POSMessageGenerator.getRePrintText(invoiceNumber);
        this.sendData(saleText);
    }

    public void sendSettlementMsg() {
        String saleText = POSMessageGenerator.getSettlementText();
        this.sendData(saleText);
    }

    /**
     * Handles the input coming from the serial port. Messages are framed by
     * {@link FrameParser}, so one event may carry part of a message or several.
     */
    private class SerialReader implements SerialPortEventListener {

        private final InputStream in;
        private final FrameParser parser = new FrameParser(new FrameParser.Listener() {
            @Override
            public void onAck() {
                requestSender.cancel();
            }

            @Override
            public void onFrame(byte[] frame) {
                // EDC ตอบแล้ว แปลว่าได้รับ request แม้ ACK จะหายไป
                requestSender.cancel();
                oReaderAgency.setRetrieveEDCMessage(HexConverter.bytesToHex(frame));
            }
        });

        public SerialReader(InputStream in) {
            this.in = in;
        }

        @Override
        public void serialEvent(SerialPortEvent arg0) {
            int data;
            try {
                // -1 คือ buffer ว่างชั่วคราว ไม่ใช่จบข้อความ
                while ((data = in.read()) > -1) {
                    parser.accept((byte) data);
                }
            } catch (IOException e) {
                LOG.log(Level.SEVERE, e.getMessage(), e);
            }
        }

    }

    public static List<String> listSerialPorts() {
        return listPorts(CommPortIdentifier.PORT_SERIAL);
    }

    public static List<String> listPorts() {
        return listPorts(-1);
    }

    public static List<String> listPorts(int portType) {
        java.util.Enumeration<CommPortIdentifier> portEnum = CommPortIdentifier.getPortIdentifiers();
        List<String> ports = new ArrayList<String>();
        while (portEnum.hasMoreElements()) {
            CommPortIdentifier portIdentifier = portEnum.nextElement();
            LOG.log(Level.INFO, "{0} - {1}", new Object[]{portIdentifier.getName(), getPortTypeName(portIdentifier.getPortType())});
            if (portType == -1 || portIdentifier.getPortType() == portType) {
                ports.add(portIdentifier.getName());
            }
        }
        return ports;
    }

    private static String getPortTypeName(int portType) {
        switch (portType) {
            case CommPortIdentifier.PORT_I2C:
                return "I2C";
            case CommPortIdentifier.PORT_PARALLEL:
                return "Parallel";
            case CommPortIdentifier.PORT_RAW:
                return "Raw";
            case CommPortIdentifier.PORT_RS485:
                return "RS485";
            case CommPortIdentifier.PORT_SERIAL:
                return "Serial";
            default:
                return "unknown type";
        }
    }

    private class OReaderAgency extends Observable {

        public void setRetrieveEDCMessage(String edcMsg) {
            setChanged();
            notifyObservers(edcMsg);
        }
    }

    private class ONotifyAgency extends Observable {

        public void sendEDCMessage(LinkedHashMap<String, Object> reponseMessageObject) {
            setChanged();
            notifyObservers(reponseMessageObject);
        }
    }
}
