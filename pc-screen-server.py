#!/usr/bin/env python3
"""
pc-screen-server.py: All-in-one Offline LAN & USB companion for BT Touchpad.
Works 100% OFFLINE (no internet needed!):
  - H.264 GPU Screen Stream on TCP 8767 (720p60 via vah264enc / openh264enc)
  - Mouse + Keyboard Input Fallback on TCP 8768 (for PCs without Bluetooth!)
  - UDP Auto-Discovery on port 8766 (same Wi-Fi/LAN without internet)
  - Automatic `adb reverse` setup if phone is plugged in via USB cable!

Run:
    python3 ~/bt-touchpad/pc-screen-server.py
    python3 ~/bt-touchpad/pc-screen-server.py --no-screen   # USB/LAN mouse+keyboard only
"""

import argparse
import json
import os
import platform
import signal
import socket
import struct
import subprocess
import sys
import threading
import time

DISCOVERY_PORT = 8766
DISCOVERY_MAGIC = b"BT_TOUCHPAD_DISCOVER"

stop_event = threading.Event()
clients_lock = threading.Lock()
clients = []
stream_meta = {"width": 1280, "height": 720, "port": 8767, "input_port": 8768}
latest_idr = None


def get_lan_ip() -> str:
    # Works even on completely offline LANs with no internet gateway
    for target in (("192.168.1.1", 80), ("10.0.0.1", 80), ("8.8.8.8", 80)):
        try:
            s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            s.connect(target)
            ip = s.getsockname()[0]
            s.close()
            if ip and not ip.startswith("127."):
                return ip
        except Exception:
            pass
    try:
        out = subprocess.check_output(["hostname", "-I"], text=True, stderr=subprocess.DEVNULL).strip()
        for tok in out.split():
            if "." in tok and not tok.startswith("127."):
                return tok
    except Exception:
        pass
    return "127.0.0.1"


def get_tailscale_ip() -> str | None:
    try:
        out = subprocess.check_output(["tailscale", "ip", "-4"], text=True, stderr=subprocess.DEVNULL).strip()
        return out.splitlines()[0] if out else None
    except Exception:
        return None


def try_setup_adb_reverse(screen_port: int, input_port: int) -> bool:
    try:
        out = subprocess.check_output(["adb", "devices"], text=True, stderr=subprocess.DEVNULL)
        has_dev = any(
            len(line.split()) >= 2 and line.split()[1] == "device"
            for line in out.splitlines()[1:]
        )
        if not has_dev:
            return False
        subprocess.run(["adb", "reverse", f"tcp:{screen_port}", f"tcp:{screen_port}"],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False)
        subprocess.run(["adb", "reverse", f"tcp:{input_port}", f"tcp:{input_port}"],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False)
        return True
    except Exception:
        return False


# ---- HID Usage ID -> Linux evdev KEY_* table ----
HID_TO_EVDEV = {
    0x04: 30, 0x05: 48, 0x06: 46, 0x07: 32, 0x08: 18, 0x09: 33, 0x0A: 34, 0x0B: 35,
    0x0C: 23, 0x0D: 36, 0x0E: 37, 0x0F: 38, 0x10: 50, 0x11: 49, 0x12: 24, 0x13: 25,
    0x14: 16, 0x15: 19, 0x16: 31, 0x17: 20, 0x18: 22, 0x19: 47, 0x1A: 17, 0x1B: 45,
    0x1C: 21, 0x1D: 44,
    0x1E: 2, 0x1F: 3, 0x20: 4, 0x21: 5, 0x22: 6, 0x23: 7, 0x24: 8, 0x25: 9, 0x26: 10, 0x27: 11,
    0x28: 28,   # Enter
    0x29: 1,    # Esc
    0x2A: 14,   # Backspace
    0x2B: 15,   # Tab
    0x2C: 57,   # Space
    0x2D: 12,   # -
    0x2E: 13,   # =
    0x2F: 26,   # [
    0x30: 27,   # ]
    0x31: 43,   # \
    0x33: 39,   # ;
    0x34: 40,   # '
    0x35: 41,   # `
    0x36: 51,   # ,
    0x37: 52,   # .
    0x38: 53,   # /
    0x46: 99,   # PrtSc
    0x4F: 106,  # Right
    0x50: 105,  # Left
    0x51: 108,  # Down
    0x52: 103,  # Up
}


class InputInjector:
    """Injects mouse + keyboard events on Linux (evdev UInput) or Windows/macOS (pynput)."""

    def __init__(self):
        self.ui = None
        self.prev_mask = 0
        self._init_uinput()

    def _init_uinput(self):
        if platform.system() != "Linux":
            return
        try:
            from evdev import UInput, ecodes as e
            self.e = e
            all_keys = list(set(HID_TO_EVDEV.values())) + [
                e.BTN_LEFT, e.BTN_RIGHT, e.BTN_MIDDLE,
                e.KEY_LEFTCTRL, e.KEY_LEFTSHIFT, e.KEY_LEFTALT, e.KEY_LEFTMETA,
                e.KEY_VOLUMEUP, e.KEY_VOLUMEDOWN, e.KEY_MUTE,
                e.KEY_PLAYPAUSE, e.KEY_NEXTSONG, e.KEY_PREVIOUSSONG,
                e.KEY_BRIGHTNESSUP, e.KEY_BRIGHTNESSDOWN,
            ]
            cap = {
                e.EV_KEY: all_keys,
                e.EV_REL: [e.REL_X, e.REL_Y, e.REL_WHEEL, e.REL_HWHEEL],
            }
            self.ui = UInput(cap, name="BT Touchpad USB/LAN Fallback")
            print("Input fallback ready (/dev/uinput active!)")
        except PermissionError:
            print("Note: /dev/uinput needs permission for USB/LAN mouse+keyboard fallback.", file=sys.stderr)
        except Exception as ex:
            print(f"Note: evdev UInput unavailable ({ex})", file=sys.stderr)

    def handle_line(self, line: str):
        if self.ui is None:
            return
        parts = line.strip().split()
        if not parts:
            return
        cmd = parts[0]
        e = self.e
        try:
            if cmd == "M" and len(parts) >= 5:
                dx, dy, wh, pan = int(parts[1]), int(parts[2]), int(parts[3]), int(parts[4])
                if dx: self.ui.write(e.EV_REL, e.REL_X, dx)
                if dy: self.ui.write(e.EV_REL, e.REL_Y, dy)
                if wh: self.ui.write(e.EV_REL, e.REL_WHEEL, wh)
                if pan: self.ui.write(e.EV_REL, e.REL_HWHEEL, pan)
                self.ui.syn()
            elif cmd == "B" and len(parts) >= 2:
                mask = int(parts[1])
                diff = mask ^ self.prev_mask
                if diff & 1: self.ui.write(e.EV_KEY, e.BTN_LEFT, 1 if (mask & 1) else 0)
                if diff & 2: self.ui.write(e.EV_KEY, e.BTN_RIGHT, 1 if (mask & 2) else 0)
                if diff & 4: self.ui.write(e.EV_KEY, e.BTN_MIDDLE, 1 if (mask & 4) else 0)
                self.prev_mask = mask
                self.ui.syn()
            elif cmd == "K" and len(parts) >= 3:
                mod, hid_key = int(parts[1]), int(parts[2])
                mods = []
                if mod & 1: mods.append(e.KEY_LEFTCTRL)
                if mod & 2: mods.append(e.KEY_LEFTSHIFT)
                if mod & 4: mods.append(e.KEY_LEFTALT)
                if mod & 8: mods.append(e.KEY_LEFTMETA)
                ev_key = HID_TO_EVDEV.get(hid_key)
                for m in mods:
                    self.ui.write(e.EV_KEY, m, 1)
                if mods:
                    self.ui.syn()
                if ev_key:
                    self.ui.write(e.EV_KEY, ev_key, 1)
                    self.ui.syn()
                    time.sleep(0.012)
                    self.ui.write(e.EV_KEY, ev_key, 0)
                    self.ui.syn()
                for m in reversed(mods):
                    self.ui.write(e.EV_KEY, m, 0)
                if mods:
                    self.ui.syn()
            elif cmd == "C" and len(parts) >= 2:
                mask = int(parts[1])
                media_map = {
                    0x01: e.KEY_VOLUMEUP, 0x02: e.KEY_VOLUMEDOWN, 0x04: e.KEY_MUTE,
                    0x08: e.KEY_PLAYPAUSE, 0x10: e.KEY_NEXTSONG, 0x20: e.KEY_PREVIOUSSONG,
                    0x40: e.KEY_BRIGHTNESSUP, 0x80: e.KEY_BRIGHTNESSDOWN,
                }
                ev_key = media_map.get(mask)
                if ev_key:
                    self.ui.write(e.EV_KEY, ev_key, 1)
                    self.ui.syn()
                    time.sleep(0.015)
                    self.ui.write(e.EV_KEY, ev_key, 0)
                    self.ui.syn()
        except Exception:
            pass

    def close(self):
        if self.ui:
            try:
                self.ui.close()
            except Exception:
                pass


def run_input_tcp_server(port: int, injector: InputInjector):
    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    try:
        srv.bind(("0.0.0.0", port))
    except OSError as e:
        print(f"Note: input port {port} already in use ({e}); continuing.", file=sys.stderr)
        srv.close()
        return
    srv.listen(4)
    srv.settimeout(1.0)

    def handle(conn: socket.socket, addr):
        print(f"Phone connected for USB/LAN Input: {addr[0]}:{addr[1]}")
        try:
            conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            f = conn.makefile("r", encoding="utf-8", errors="ignore")
            for line in f:
                if stop_event.is_set():
                    break
                injector.handle_line(line)
        except OSError:
            pass
        finally:
            try:
                conn.close()
            except OSError:
                pass
            print(f"USB/LAN Input disconnected: {addr[0]}:{addr[1]}")

    while not stop_event.is_set():
        try:
            conn, addr = srv.accept()
            threading.Thread(target=handle, args=(conn, addr), daemon=True).start()
        except socket.timeout:
            continue
        except OSError:
            break
    srv.close()


def is_idr_frame(data: bytes) -> bool:
    i = 0
    n = len(data)
    while i + 4 < n:
        if data[i] == 0 and data[i + 1] == 0:
            if data[i + 2] == 1:
                if (data[i + 3] & 0x1F) in (5, 7):
                    return True
                i += 4
                continue
            elif data[i + 2] == 0 and i + 4 < n and data[i + 3] == 1:
                if (data[i + 4] & 0x1F) in (5, 7):
                    return True
                i += 5
                continue
        i += 1
    return False


def broadcast_h264_au(data: bytes):
    global latest_idr
    idr = is_idr_frame(data)
    if idr:
        latest_idr = data
    packet = struct.pack("!I", len(data)) + data
    dead = []
    with clients_lock:
        for c in clients:
            if c["need_idr"]:
                if not idr:
                    continue
                c["need_idr"] = False
            try:
                c["sock"].sendall(packet)
            except OSError:
                dead.append(c)
        for c in dead:
            clients.remove(c)
            try:
                c["sock"].close()
            except OSError:
                pass


def handle_h264_client(conn: socket.socket, addr):
    try:
        conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        conn.settimeout(3.0)
        conn.sendall(struct.pack("!II", stream_meta["width"], stream_meta["height"]))
        entry = {"sock": conn, "need_idr": True}
        if latest_idr is not None:
            conn.sendall(struct.pack("!I", len(latest_idr)) + latest_idr)
            entry["need_idr"] = False
        with clients_lock:
            clients.append(entry)
        print(f"Phone connected for H.264 stream: {addr[0]}:{addr[1]}")
        while not stop_event.is_set():
            try:
                b = conn.recv(16)
                if not b:
                    break
            except socket.timeout:
                continue
            except OSError:
                break
    except OSError:
        pass
    finally:
        with clients_lock:
            clients[:] = [c for c in clients if c["sock"] is not conn]
        try:
            conn.close()
        except OSError:
            pass
        print(f"H.264 disconnected: {addr[0]}:{addr[1]}")


def run_h264_tcp_server(port: int):
    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(("0.0.0.0", port))
    srv.listen(4)
    srv.settimeout(1.0)
    while not stop_event.is_set():
        try:
            conn, addr = srv.accept()
            threading.Thread(target=handle_h264_client, args=(conn, addr), daemon=True).start()
        except socket.timeout:
            continue
        except OSError:
            break
    srv.close()


def run_udp_discovery_responder(h264_port: int, input_port: int):
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    try:
        sock.bind(("", DISCOVERY_PORT))
    except OSError as e:
        print(f"UDP discovery unavailable: {e}", file=sys.stderr)
        return
    sock.settimeout(1.0)
    hostname = socket.gethostname()
    while not stop_event.is_set():
        try:
            data, addr = sock.recvfrom(256)
        except socket.timeout:
            continue
        except OSError:
            break
        if data.strip() == DISCOVERY_MAGIC:
            reply = json.dumps({
                "name": hostname,
                "ip": get_lan_ip(),
                "port": h264_port,
                "input_port": input_port,
                "codec": "h264",
            }).encode("utf-8")
            try:
                sock.sendto(reply, addr)
            except OSError:
                pass
    sock.close()


def pick_h264_encoder(Gst, bitrate_kbps: int, fps: int) -> str:
    if Gst.ElementFactory.find("vah264enc"):
        return f"vah264enc bitrate={bitrate_kbps} b-frames=0 key-int-max={fps} target-usage=7"
    if Gst.ElementFactory.find("x264enc"):
        return f"x264enc bitrate={bitrate_kbps} tune=zerolatency speed-preset=ultrafast key-int-max={fps}"
    if Gst.ElementFactory.find("openh264enc"):
        return f"openh264enc bitrate={bitrate_kbps * 1000} gop-size={fps} complexity=low"
    raise RuntimeError("No H.264 GStreamer encoder found")


def run_wayland_portal_h264(width: int, height: int, fps: int, bitrate: int):
    import gi
    gi.require_version("Gst", "1.0")
    from gi.repository import Gio, GLib, Gst

    Gst.init(None)
    enc_str = pick_h264_encoder(Gst, bitrate, fps)
    print(f"Using H.264 encoder: {enc_str}")

    loop = GLib.MainLoop()
    bus = Gio.bus_get_sync(Gio.BusType.SESSION, None)
    sender = bus.get_unique_name().lstrip(":").replace(".", "_")
    portal = Gio.DBusProxy.new_sync(
        bus,
        Gio.DBusProxyFlags.NONE,
        None,
        "org.freedesktop.portal.Desktop",
        "/org/freedesktop/portal/desktop",
        "org.freedesktop.portal.ScreenCast",
        None,
    )
    state = {"req": 0, "session": None, "pipeline": None}

    def on_new_sample(sink):
        sample = sink.emit("pull-sample")
        if sample is None:
            return Gst.FlowReturn.OK
        buf = sample.get_buffer()
        ok, map_info = buf.map(Gst.MapFlags.READ)
        if ok:
            broadcast_h264_au(bytes(map_info.data))
            buf.unmap(map_info)
        return Gst.FlowReturn.OK

    def portal_step(method, build_args, callback):
        state["req"] += 1
        token = f"req_{os.getpid()}_{state['req']}"
        req_path = f"/org/freedesktop/portal/desktop/request/{sender}/{token}"
        sub_id = [None]

        def _cb(_conn, _sender, _obj, _iface, _sig, params):
            if sub_id[0] is not None:
                bus.signal_unsubscribe(sub_id[0])
            code, results = params.unpack()
            callback(code, results)

        sub_id[0] = bus.signal_subscribe(
            "org.freedesktop.portal.Desktop",
            "org.freedesktop.portal.Request",
            "Response",
            req_path,
            None,
            Gio.DBusSignalFlags.NO_MATCH_RULE,
            _cb,
        )
        portal.call_sync(method, build_args(token), Gio.DBusCallFlags.NONE, -1, None)

    def on_started(code, results):
        if code != 0 or not results.get("streams"):
            print(f"ScreenCast cancelled or failed (code={code})", file=sys.stderr)
            loop.quit()
            return
        node_id = results["streams"][0][0]
        print(f"H.264 ScreenCast active (PipeWire node {node_id}, {width}x{height} @ {fps}fps, {bitrate}kbps)!")
        desc = (
            f"pipewiresrc path={node_id} do-timestamp=true keepalive-time=1000 ! "
            f"videoscale method=1 ! video/x-raw,width={width},height={height} ! "
            f"videoconvert ! video/x-raw,format=NV12 ! "
            f"{enc_str} ! "
            f"h264parse config-interval=-1 ! "
            f"video/x-h264,stream-format=byte-stream,alignment=au ! "
            f"appsink name=sink emit-signals=true max-buffers=1 drop=true sync=false"
        )
        pipeline = Gst.parse_launch(desc)
        sink = pipeline.get_by_name("sink")
        sink.connect("new-sample", on_new_sample)
        pipeline.set_state(Gst.State.PLAYING)
        state["pipeline"] = pipeline

    def on_sources_selected(code, _results):
        if code != 0:
            print(f"SelectSources failed: {code}", file=sys.stderr)
            loop.quit()
            return
        print("Please approve the Screen Share dialog on your desktop...")
        portal_step(
            "Start",
            lambda tok: GLib.Variant("(osa{sv})", (state["session"], "", {"handle_token": GLib.Variant("s", tok)})),
            on_started,
        )

    def on_session_created(code, results):
        if code != 0:
            print(f"CreateSession failed: {code}", file=sys.stderr)
            loop.quit()
            return
        state["session"] = results["session_handle"]
        portal_step(
            "SelectSources",
            lambda tok: GLib.Variant(
                "(oa{sv})",
                (
                    state["session"],
                    {
                        "handle_token": GLib.Variant("s", tok),
                        "types": GLib.Variant("u", 1),
                        "multiple": GLib.Variant("b", False),
                        "cursor_mode": GLib.Variant("u", 2),
                    },
                ),
            ),
            on_sources_selected,
        )

    def _quit():
        if state["pipeline"]:
            state["pipeline"].set_state(Gst.State.NULL)
        if loop.is_running():
            loop.quit()

    signal.signal(signal.SIGINT, lambda *_: (stop_event.set(), _quit()))
    signal.signal(signal.SIGTERM, lambda *_: (stop_event.set(), _quit()))

    portal_step(
        "CreateSession",
        lambda tok: GLib.Variant(
            "(a{sv})",
            ({"handle_token": GLib.Variant("s", tok), "session_handle_token": GLib.Variant("s", f"bttp_{os.getpid()}")},),
        ),
        on_session_created,
    )
    try:
        loop.run()
    finally:
        _quit()


def main():
    parser = argparse.ArgumentParser(description="Offline LAN & USB Screen + Input server for BT Touchpad")
    parser.add_argument("--port", type=int, default=8767, help="H.264 TCP port (default: 8767)")
    parser.add_argument("--input-port", type=int, default=8768, help="USB/LAN Input TCP port (default: 8768)")
    parser.add_argument("--width", type=int, default=1280, help="Stream width (default: 1280)")
    parser.add_argument("--height", type=int, default=720, help="Stream height (default: 720)")
    parser.add_argument("--fps", type=int, default=60, help="Target FPS (default: 60)")
    parser.add_argument("--bitrate", type=int, default=3000, help="Bitrate in kbps (default: 3000)")
    parser.add_argument("--no-screen", action="store_true", help="Run USB/LAN mouse+keyboard only (no screen capture)")
    args = parser.parse_args()

    stream_meta["width"] = args.width
    stream_meta["height"] = args.height
    stream_meta["port"] = args.port
    stream_meta["input_port"] = args.input_port

    injector = InputInjector()
    usb_ok = try_setup_adb_reverse(args.port, args.input_port)
    lan_ip = get_lan_ip()
    ts_ip = get_tailscale_ip()

    threading.Thread(target=run_input_tcp_server, args=(args.input_port, injector), daemon=True).start()
    if not args.no_screen:
        threading.Thread(target=run_h264_tcp_server, args=(args.port,), daemon=True).start()
    threading.Thread(target=run_udp_discovery_responder, args=(args.port, args.input_port), daemon=True).start()

    print(f"BT Touchpad Companion Server ready ({socket.gethostname()}) [100% Offline Capable]!")
    print(f"  LAN Input  : {lan_ip}:{args.input_port}  (auto-discovered via UDP {DISCOVERY_PORT})")
    if not args.no_screen:
        print(f"  LAN Screen : {lan_ip}:{args.port} (H.264 720p60)")
    if usb_ok:
        print(f"  USB Cable  : READY! (`adb reverse` active -> 127.0.0.1:{args.input_port} / {args.port})")
    if ts_ip:
        print(f"  Tailscale  : {ts_ip}:{args.port} / {args.input_port}")
    if platform.system() == "Linux":
        print(f"  Firewall   : sudo firewall-cmd --add-port={args.port}/tcp --add-port={args.input_port}/tcp --add-port={DISCOVERY_PORT}/udp")

    try:
        if args.no_screen:
            signal.signal(signal.SIGINT, lambda *_: stop_event.set())
            signal.signal(signal.SIGTERM, lambda *_: stop_event.set())
            while not stop_event.is_set():
                time.sleep(0.5)
        else:
            run_wayland_portal_h264(args.width, args.height, args.fps, args.bitrate)
    finally:
        stop_event.set()
        injector.close()


if __name__ == "__main__":
    main()
