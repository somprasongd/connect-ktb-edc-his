package com.github.somprasongd.edc.util;

import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * ส่ง request ไปยัง EDC และส่งซ้ำถ้าไม่ได้ ACK ภายในเวลาที่กำหนด การรอ ACK ใช้
 * timer จึงไม่ block ทั้ง thread ที่เรียกส่งและ thread ที่รับ event ของ serial
 * port
 */
class RequestSender {

    interface Transport {

        void write(byte[] data);

        /**
         * ส่งครบทุกรอบแล้วยังไม่ได้ ACK (เรียกจาก thread ของ timer)
         */
        void onNoAck();
    }

    private static final Logger LOG = Logger.getLogger(RequestSender.class.getName());

    private static class Request {

        private final byte[] data;
        private int attempts = 1;
        private ScheduledFuture<?> timeout;

        private Request(byte[] data) {
            this.data = data;
        }
    }

    private final Transport transport;
    private final ScheduledThreadPoolExecutor timer;
    private Request pending; // guarded by this
    private long ackTimeoutMillis = EDCConnect.DEFAULT_ACK_TIMEOUT_MILLIS; // guarded by this
    private int maxAttempts = EDCConnect.DEFAULT_MAX_SEND_ATTEMPTS; // guarded by this

    RequestSender(Transport transport) {
        this.transport = transport;
        timer = new ScheduledThreadPoolExecutor(1, task -> {
            Thread thread = new Thread(task, "edc-ack-timer");
            thread.setDaemon(true);
            return thread;
        });
        timer.setRemoveOnCancelPolicy(true);
        // ไม่ให้ thread ค้างอยู่เมื่อไม่มี request
        timer.setKeepAliveTime(10, TimeUnit.SECONDS);
        timer.allowCoreThreadTimeOut(true);
    }

    synchronized void setAckTimeoutMillis(long ackTimeoutMillis) {
        this.ackTimeoutMillis = ackTimeoutMillis;
    }

    synchronized void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    /**
     * ส่ง request ใหม่ ถ้ายังรอ ACK ของ request ก่อนหน้าอยู่จะเลิกรอ
     */
    void send(byte[] data) {
        Request request = new Request(data);
        synchronized (this) {
            cancel();
            // ต้องตั้งก่อนเขียน เพราะ ACK อาจมาถึงก่อน write คืนค่า
            pending = request;
        }
        transmit(request);
    }

    /**
     * EDC ได้รับ request แล้ว หรือไม่ต้องการรอ ACK อีก
     */
    synchronized void cancel() {
        if (pending != null && pending.timeout != null) {
            pending.timeout.cancel(false);
        }
        pending = null;
    }

    private void transmit(Request request) {
        try {
            // ห้ามเขียนขณะถือ lock ไม่อย่างนั้น thread ที่รับ ACK จะต้องรอ
            transport.write(request.data);
        } catch (RuntimeException ex) {
            clear(request);
            throw ex;
        }
        synchronized (this) {
            if (pending == request) {
                request.timeout = timer.schedule(() -> onTimeout(request), ackTimeoutMillis, TimeUnit.MILLISECONDS);
            }
        }
    }

    private synchronized void clear(Request request) {
        if (pending == request) {
            pending = null;
        }
    }

    private void onTimeout(Request request) {
        boolean resend;
        synchronized (this) {
            if (pending != request) {
                return;
            }
            resend = request.attempts < maxAttempts;
            if (resend) {
                request.attempts++;
            } else {
                pending = null;
            }
        }
        try {
            if (resend) {
                LOG.log(Level.WARNING, "No ACK from EDC, sending attempt {0}", request.attempts);
                transmit(request);
                return;
            }
        } catch (RuntimeException ex) {
            LOG.log(Level.SEVERE, "Cannot resend request to EDC", ex);
        }
        LOG.log(Level.SEVERE, "No ACK from EDC after {0} attempts", request.attempts);
        try {
            transport.onNoAck();
        } catch (RuntimeException ex) {
            LOG.log(Level.SEVERE, "Observer failed while handling missing ACK", ex);
        }
    }
}
