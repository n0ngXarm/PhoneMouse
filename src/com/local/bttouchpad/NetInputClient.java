package com.local.bttouchpad;

import android.util.Log;

import java.io.BufferedOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Ultra-lightweight TCP fallback client for Mouse + Keyboard + Media input
 * over USB (`adb reverse` -> 127.0.0.1:8768) or Offline Wi-Fi/LAN (port 8768).
 */
public final class NetInputClient {
    private static final String TAG = "BTTouchpad";

    public interface Listener {
        void onConnected(String label);
        void onDisconnected(String reason);
    }

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private volatile Socket sock;
    private volatile OutputStream out;
    private volatile boolean connected = false;
    private volatile Listener listener;
    private int lastMask = 0;

    public boolean isConnected() {
        return connected;
    }

    public void connect(String host, int port, String label, Listener listener) {
        disconnect();
        this.listener = listener;
        io.execute(() -> {
            try {
                Socket s = new Socket();
                s.setTcpNoDelay(true);
                s.connect(new InetSocketAddress(host, port), 1800);
                sock = s;
                out = new BufferedOutputStream(s.getOutputStream(), 1024);
                connected = true;
                lastMask = 0;
                Log.d(TAG, "NetInput connected to " + host + ":" + port);
                if (listener != null) listener.onConnected(label);
            } catch (Exception e) {
                connected = false;
                Log.w(TAG, "NetInput connect failed (" + host + ":" + port + "): " + e.getMessage());
                if (listener != null) listener.onDisconnected(e.getMessage());
            }
        });
    }

    public void sendMouse(int mask, int dx, int dy, int wheel, int pan) {
        if (!connected) return;
        io.execute(() -> {
            if (!connected) return;
            try {
                if (mask != lastMask) {
                    lastMask = mask;
                    writeLine("B " + mask + "\n");
                }
                if (dx != 0 || dy != 0 || wheel != 0 || pan != 0) {
                    writeLine("M " + dx + " " + dy + " " + wheel + " " + pan + "\n");
                }
            } catch (Exception e) {
                handleFailure(e.getMessage());
            }
        });
    }

    public void sendKey(int mod, int keycode) {
        if (!connected) return;
        io.execute(() -> {
            if (!connected) return;
            try {
                writeLine("K " + mod + " " + keycode + "\n");
            } catch (Exception e) {
                handleFailure(e.getMessage());
            }
        });
    }

    public void sendMedia(int mask) {
        if (!connected) return;
        io.execute(() -> {
            if (!connected) return;
            try {
                writeLine("C " + (mask & 0xFF) + "\n");
            } catch (Exception e) {
                handleFailure(e.getMessage());
            }
        });
    }

    private void writeLine(String s) throws Exception {
        OutputStream os = out;
        if (os == null) throw new IllegalStateException("Closed");
        os.write(s.getBytes(StandardCharsets.US_ASCII));
        os.flush();
    }

    private void handleFailure(String msg) {
        boolean was = connected;
        disconnect();
        if (was && listener != null) {
            listener.onDisconnected(msg);
        }
    }

    public void disconnect() {
        connected = false;
        Socket s = sock;
        sock = null;
        out = null;
        if (s != null) {
            try { s.close(); } catch (Exception ignored) {}
        }
    }
}
