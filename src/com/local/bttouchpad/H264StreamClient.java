package com.local.bttouchpad;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Build;
import android.util.Log;
import android.view.Surface;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;

/**
 * Hardware-accelerated low-latency H.264 TCP stream client using Android MediaCodec.
 * Protocol:
 *   Header: int32 width, int32 height (big-endian)
 *   Loop:   int32 length (big-endian), byte[length] Annex-B Access Unit
 */
public final class H264StreamClient {
    private static final String TAG = "BTTouchpad";

    public interface StatusListener {
        void onConnected(int width, int height);
        void onError(String message);
    }

    private volatile boolean running = false;
    private volatile Socket activeSock;
    private Thread worker;

    public void start(String rawHostPort, Surface surface, StatusListener listener) {
        stop();
        String[] hp = parseHostPort(rawHostPort);
        final String host = hp[0];
        final int port = Integer.parseInt(hp[1]);
        running = true;

        worker = new Thread(() -> {
            while (running) {
                Socket sock = null;
                MediaCodec codec = null;
                try {
                    sock = new Socket();
                    activeSock = sock;
                    sock.setTcpNoDelay(true);
                    sock.connect(new InetSocketAddress(host, port), 3500);
                    sock.setSoTimeout(5000);

                    DataInputStream in = new DataInputStream(new BufferedInputStream(sock.getInputStream(), 131072));
                    int width = in.readInt();
                    int height = in.readInt();
                    if (width <= 0 || width > 4096 || height <= 0 || height > 4096) {
                        throw new IllegalStateException("Invalid resolution " + width + "x" + height);
                    }

                    MediaFormat fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        fmt.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
                    }
                    codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
                    codec.configure(fmt, surface, null, 0);
                    codec.start();
                    listener.onConnected(width, height);

                    MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                    byte[] frameBuf = new byte[131072];
                    long ptsUs = 0;

                    while (running) {
                        int len = in.readInt();
                        if (len <= 0 || len > 4 * 1024 * 1024) {
                            throw new IllegalStateException("Bad AU length " + len);
                        }
                        if (frameBuf.length < len) {
                            frameBuf = new byte[len];
                        }
                        in.readFully(frameBuf, 0, len);

                        int inIdx = codec.dequeueInputBuffer(10000);
                        if (inIdx >= 0) {
                            ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                            if (inBuf != null) {
                                inBuf.clear();
                                inBuf.put(frameBuf, 0, len);
                                codec.queueInputBuffer(inIdx, 0, len, ptsUs, 0);
                                ptsUs += 16666;
                            }
                        }

                        // Drain all ready frames immediately for minimum glass-to-glass latency
                        int outIdx;
                        while ((outIdx = codec.dequeueOutputBuffer(info, 0)) >= 0) {
                            codec.releaseOutputBuffer(outIdx, true);
                        }
                    }
                } catch (Exception e) {
                    if (running) {
                        Log.w(TAG, "H264 stream error: " + e.getMessage());
                        listener.onError(e.getMessage() != null ? e.getMessage() : "H.264 error");
                        try {
                            Thread.sleep(1000);
                        } catch (InterruptedException ignored) {
                            break;
                        }
                    }
                } finally {
                    if (codec != null) {
                        try { codec.stop(); } catch (Exception ignored) {}
                        try { codec.release(); } catch (Exception ignored) {}
                    }
                    if (sock != null) {
                        try { sock.close(); } catch (Exception ignored) {}
                    }
                    activeSock = null;
                }
            }
        }, "H264StreamThread");
        worker.start();
    }

    public void stop() {
        running = false;
        Socket s = activeSock;
        if (s != null) {
            try { s.close(); } catch (Exception ignored) {}
        }
        Thread t = worker;
        if (t != null) {
            t.interrupt();
            worker = null;
        }
    }

    private static String[] parseHostPort(String raw) {
        String s = raw.trim();
        if (s.startsWith("http://")) s = s.substring(7);
        else if (s.startsWith("https://")) s = s.substring(8);
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        int colon = s.lastIndexOf(':');
        if (colon > 0) {
            String host = s.substring(0, colon);
            String portStr = s.substring(colon + 1);
            // Upgrade old MJPEG 8765 port to H.264 8767 automatically
            if ("8765".equals(portStr)) portStr = "8767";
            return new String[] { host, portStr };
        }
        return new String[] { s, "8767" };
    }
}
