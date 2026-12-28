package com.local.bttouchpad;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Low-latency MJPEG-over-HTTP client with bulk Content-Length reads,
 * stale-frame skipping, and UDP LAN auto-discovery (port 8766).
 */
public final class MjpegStreamClient {
    private static final String TAG = "BTTouchpad";
    private static final int DISCOVERY_PORT = 8766;
    private static final byte[] DISCOVERY_MAGIC = "BT_TOUCHPAD_DISCOVER".getBytes(StandardCharsets.US_ASCII);

    public static final class DiscoveredHost {
        public final String name;
        public final String ip;
        public final int port;

        public DiscoveredHost(String name, String ip, int port) {
            this.name = name;
            this.ip = ip;
            this.port = port;
        }

        public String url() {
            return "http://" + ip + ":" + port + "/stream";
        }
    }

    public interface FrameListener {
        void onFrame(Bitmap bitmap);
        void onError(String message);
    }

    private volatile boolean running = false;
    private Thread worker;
    private volatile HttpURLConnection activeConn;
    private final AtomicBoolean framePendingUi = new AtomicBoolean(false);

    public void markFrameRendered() {
        framePendingUi.set(false);
    }

    public static List<DiscoveredHost> discoverHosts(int timeoutMs) {
        Map<String, DiscoveredHost> found = new LinkedHashMap<>();
        DatagramSocket sock = null;
        try {
            sock = new DatagramSocket();
            sock.setBroadcast(true);
            sock.setSoTimeout(300);
            DatagramPacket req = new DatagramPacket(
                    DISCOVERY_MAGIC,
                    DISCOVERY_MAGIC.length,
                    InetAddress.getByName("255.255.255.255"),
                    DISCOVERY_PORT
            );
            sock.send(req);

            long deadline = System.currentTimeMillis() + timeoutMs;
            byte[] buf = new byte[512];
            while (System.currentTimeMillis() < deadline) {
                DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                try {
                    sock.receive(pkt);
                    String jsonStr = new String(pkt.getData(), 0, pkt.getLength(), StandardCharsets.UTF_8);
                    JSONObject obj = new JSONObject(jsonStr);
                    String ip = obj.optString("ip", pkt.getAddress().getHostAddress());
                    String name = obj.optString("name", ip);
                    int port = obj.optInt("port", 8765);
                    found.put(ip + ":" + port, new DiscoveredHost(name, ip, port));
                } catch (java.net.SocketTimeoutException ignored) {
                } catch (Exception e) {
                    Log.w(TAG, "Bad discovery packet: " + e.getMessage());
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "UDP discovery error: " + e.getMessage());
        } finally {
            if (sock != null) sock.close();
        }
        return new ArrayList<>(found.values());
    }

    public void start(String rawUrl, FrameListener listener) {
        stop();
        final String urlStr = normalizeUrl(rawUrl);
        running = true;
        framePendingUi.set(false);

        worker = new Thread(() -> {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inPreferredConfig = Bitmap.Config.RGB_565; // 2x faster decode & half RAM

            while (running) {
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) new URL(urlStr).openConnection();
                    activeConn = conn;
                    conn.setConnectTimeout(3500);
                    conn.setReadTimeout(5000);
                    conn.setUseCaches(false);
                    conn.setDoInput(true);
                    conn.connect();

                    int code = conn.getResponseCode();
                    if (code != 200) {
                        listener.onError("HTTP " + code);
                        Thread.sleep(1000);
                        continue;
                    }

                    DataInputStream in = new DataInputStream(new BufferedInputStream(conn.getInputStream(), 65536));
                    byte[] frameBuf = new byte[65536];

                    while (running) {
                        int contentLen = readPartContentLength(in);
                        if (contentLen <= 0 || contentLen > 2 * 1024 * 1024) {
                            break;
                        }
                        if (frameBuf.length < contentLen) {
                            frameBuf = new byte[contentLen];
                        }
                        in.readFully(frameBuf, 0, contentLen);

                        // Drop frame if UI is still drawing previous frame (zero latency buildup!)
                        if (framePendingUi.compareAndSet(false, true)) {
                            Bitmap bmp = BitmapFactory.decodeByteArray(frameBuf, 0, contentLen, opts);
                            if (bmp != null) {
                                listener.onFrame(bmp);
                            } else {
                                framePendingUi.set(false);
                            }
                        }
                    }
                } catch (Exception e) {
                    if (running) {
                        Log.w(TAG, "MJPEG stream error: " + e.getMessage());
                        listener.onError(e.getMessage() != null ? e.getMessage() : "Stream error");
                        try {
                            Thread.sleep(1000);
                        } catch (InterruptedException ignored) {
                            break;
                        }
                    }
                } finally {
                    if (conn != null) {
                        try { conn.disconnect(); } catch (Exception ignored) {}
                    }
                    activeConn = null;
                }
            }
        }, "MjpegStreamThread");
        worker.start();
    }

    private static int readPartContentLength(DataInputStream in) throws Exception {
        int contentLen = -1;
        StringBuilder sb = new StringBuilder(64);
        while (true) {
            sb.setLength(0);
            int c;
            while ((c = in.read()) != -1) {
                if (c == '\n') break;
                if (c != '\r') sb.append((char) c);
            }
            if (c == -1) throw new EOFException("Stream ended");
            String line = sb.toString();
            if (line.isEmpty()) {
                if (contentLen > 0) return contentLen;
            } else if (line.regionMatches(true, 0, "Content-Length:", 0, 15)) {
                try {
                    contentLen = Integer.parseInt(line.substring(15).trim());
                } catch (NumberFormatException ignored) {}
            }
        }
    }

    public void stop() {
        running = false;
        framePendingUi.set(false);
        HttpURLConnection c = activeConn;
        if (c != null) {
            try { c.disconnect(); } catch (Exception ignored) {}
        }
        Thread t = worker;
        if (t != null) {
            t.interrupt();
            worker = null;
        }
    }

    private static String normalizeUrl(String input) {
        String s = input.trim();
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            s = "http://" + s;
        }
        int schemeEnd = s.indexOf("://") + 3;
        if (s.indexOf('/', schemeEnd) == -1) {
            if (s.indexOf(':', schemeEnd) == -1) {
                s = s + ":8765/stream";
            } else {
                s = s + "/stream";
            }
        }
        return s;
    }
}
