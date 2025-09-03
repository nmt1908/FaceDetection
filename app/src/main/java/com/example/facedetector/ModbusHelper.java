package com.example.facedetector;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

import android.util.Log;

public final class ModbusHelper {
    private static final String TAG = "ModbusHelper";

    private ModbusHelper() {}

    /** Kiểm tra kết nối TCP tới host:port (không gửi Modbus) */
    public static boolean canConnect(String host, int port, int timeoutMs) {
        Socket s = null;
        try {
            s = new Socket();
            s.connect(new InetSocketAddress(host, port), timeoutMs);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "canConnect: " + e.getMessage());
            return false;
        } finally {
            try { if (s != null) s.close(); } catch (Exception ignored) {}
        }
    }

    /** Ghi 1 coil (FC05) và CHỜ đọc phản hồi echo (chuẩn Modbus TCP). */
    public static boolean writeSingleCoil(String host, int port, int unitId,
                                          int coilAddr, boolean on, int timeoutMs) {
        Socket s = null;
        try {
            s = new Socket();
            s.setTcpNoDelay(true);
            s.setKeepAlive(false);
            s.connect(new InetSocketAddress(host, port), timeoutMs);
            s.setSoTimeout(timeoutMs);

            byte[] req = buildFc05(unitId, coilAddr, on);
            OutputStream os = s.getOutputStream();
            InputStream  is = s.getInputStream();
            os.write(req);
            os.flush();

            byte[] resp = new byte[12]; // MBAP(7)+PDU(5)
            int read = readFully(is, resp, 0, 12, timeoutMs);
            boolean ok = read >= 12 && resp[7] == 0x05;
            Log.d(TAG, "writeSingleCoil echo=" + ok + " coil=" + coilAddr + " on=" + on + " read=" + read);
            return ok;
        } catch (Exception e) {
            Log.e(TAG, "writeSingleCoil err: " + e.getMessage());
            return false;
        } finally {
            try { if (s != null) s.close(); } catch (Exception ignored) {}
        }
    }

    /** Ghi 1 coil (FC05) nhưng KHÔNG chờ đọc – giống cách bạn dùng `printf|nc`. */
    public static boolean writeSingleCoilFireAndForget(String host, int port, int unitId,
                                                       int coilAddr, boolean on, int timeoutMs) {
        Socket s = null;
        try {
            s = new Socket();
            s.setTcpNoDelay(true);
            s.setKeepAlive(false);
            s.connect(new InetSocketAddress(host, port), timeoutMs);

            byte[] req = buildFc05(unitId, coilAddr, on);
            OutputStream os = s.getOutputStream();
            os.write(req);
            os.flush();
            // Không đọc. Đóng luôn để “đập” giống nc.
            return true;
        } catch (Exception e) {
            Log.e(TAG, "writeSingleCoilFF err: " + e.getMessage());
            return false;
        } finally {
            try { if (s != null) s.close(); } catch (Exception ignored) {}
        }
    }

    /** Đọc N coils (FC01) – để debug hiển thị trạng thái. */
    public static boolean[] readCoils(String host, int port, int unitId,
                                      int startAddr, int count, int timeoutMs) {
        Socket s = null;
        try {
            s = new Socket();
            s.setTcpNoDelay(true);
            s.setKeepAlive(false);
            s.connect(new InetSocketAddress(host, port), timeoutMs);
            s.setSoTimeout(timeoutMs);

            byte[] req = new byte[12];
            short trans = (short) (System.currentTimeMillis() & 0xFFFF);
            putShortBE(req, 0, trans);
            putShortBE(req, 2, (short) 0x0000);
            putShortBE(req, 4, (short) 0x0006);
            req[6] = (byte) (unitId & 0xFF);
            req[7] = 0x01; // FC01
            putShortBE(req, 8,  (short) startAddr);
            putShortBE(req, 10, (short) count);

            OutputStream os = s.getOutputStream();
            InputStream  is = s.getInputStream();
            os.write(req);
            os.flush();

            byte[] head = new byte[9]; // MBAP(7)+FC(1)+byteCount(1)
            int r1 = readFully(is, head, 0, 9, timeoutMs);
            if (r1 < 9 || head[7] != 0x01) return null;

            int byteCount = head[8] & 0xFF;
            byte[] data = new byte[byteCount];
            int r2 = readFully(is, data, 0, byteCount, timeoutMs);
            if (r2 < byteCount) return null;

            boolean[] out = new boolean[count];
            for (int i = 0; i < count; i++) {
                int byteIdx = i / 8, bitIdx = i % 8;
                out[i] = ((data[byteIdx] >> bitIdx) & 1) == 1;
            }
            return out;
        } catch (Exception e) {
            Log.e(TAG, "readCoils err: " + e.getMessage());
            return null;
        } finally {
            try { if (s != null) s.close(); } catch (Exception ignored) {}
        }
    }

    // ===== utils =====
    private static byte[] buildFc05(int unitId, int coilAddr, boolean on) {
        byte[] req = new byte[12];
        short trans = (short) (System.currentTimeMillis() & 0xFFFF);
        putShortBE(req, 0, trans);          // Transaction
        putShortBE(req, 2, (short) 0x0000); // Protocol
        putShortBE(req, 4, (short) 0x0006); // Length
        req[6] = (byte) (unitId & 0xFF);    // Unit
        req[7] = 0x05;                      // FC05
        putShortBE(req, 8,  (short) coilAddr);
        putShortBE(req, 10, on ? (short) 0xFF00 : (short) 0x0000);
        return req;
    }

    private static void putShortBE(byte[] a, int off, short v) {
        a[off]   = (byte) ((v >> 8) & 0xFF);
        a[off+1] = (byte) (v & 0xFF);
    }

    private static int readFully(InputStream is, byte[] b, int off, int len, int timeoutMs)
            throws java.io.IOException {
        int total = 0;
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (total < len && System.currentTimeMillis() < deadline) {
            int r = is.read(b, off + total, len - total);
            if (r < 0) break;
            total += r;
        }
        return total;
    }
}
