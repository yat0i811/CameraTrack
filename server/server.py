#!/usr/bin/env python3
"""CameraTrack Server — receives JPEG streams from Android clients and displays them."""

import sys
import socket
import threading
import struct
import time
from queue import Queue, Empty

import numpy as np
import cv2
from PyQt5.QtWidgets import (
    QApplication, QMainWindow, QWidget, QGridLayout,
    QLabel, QVBoxLayout, QHBoxLayout, QPushButton,
    QSpinBox, QGroupBox, QStatusBar, QScrollArea, QSizePolicy,
)
from PyQt5.QtCore import Qt, QTimer, pyqtSignal, QObject
from PyQt5.QtGui import QImage, QPixmap, QFont

DEFAULT_PORT = 9999
MAGIC = b"STRM"
MAX_FRAME_BYTES = 20 * 1024 * 1024  # 20 MB safety cap


# ---------------------------------------------------------------------------
# Network layer
# ---------------------------------------------------------------------------

class ClientHandler(QObject):
    frame_received = pyqtSignal(str, bytes)
    disconnected = pyqtSignal(str)

    def __init__(self, conn: socket.socket, addr, client_id: str):
        super().__init__()
        self.conn = conn
        self.addr = addr
        self.client_id = client_id
        self.running = False
        self.fps = 0.0
        self._fps_count = 0
        self._fps_t = time.monotonic()

    def start(self):
        self.running = True
        threading.Thread(target=self._loop, daemon=True, name=f"rx-{self.client_id}").start()

    def stop(self):
        self.running = False
        for fn in (self.conn.shutdown, self.conn.close):
            try:
                fn(socket.SHUT_RDWR) if fn is self.conn.shutdown else fn()
            except Exception:
                pass

    # --- helpers ---

    def _recv_exact(self, n: int) -> bytes:
        buf = bytearray(n)
        view = memoryview(buf)
        pos = 0
        while pos < n:
            got = self.conn.recv_into(view[pos:], n - pos)
            if got == 0:
                raise ConnectionError("peer closed connection")
            pos += got
        return bytes(buf)

    def _update_fps(self):
        self._fps_count += 1
        now = time.monotonic()
        elapsed = now - self._fps_t
        if elapsed >= 1.0:
            self.fps = self._fps_count / elapsed
            self._fps_count = 0
            self._fps_t = now

    def _loop(self):
        try:
            while self.running:
                header = self._recv_exact(8)
                if header[:4] != MAGIC:
                    continue
                size = struct.unpack(">I", header[4:8])[0]
                if size == 0 or size > MAX_FRAME_BYTES:
                    continue
                data = self._recv_exact(size)
                self._update_fps()
                self.frame_received.emit(self.client_id, data)
        except Exception:
            pass
        finally:
            self.disconnected.emit(self.client_id)


class StreamServer(QObject):
    client_connected = pyqtSignal(str, str)      # client_id, "ip:port"
    client_disconnected = pyqtSignal(str)
    frame_received = pyqtSignal(str, bytes)

    def __init__(self, port: int = DEFAULT_PORT):
        super().__init__()
        self.port = port
        self.running = False
        self._sock: socket.socket | None = None
        self.clients: dict[str, ClientHandler] = {}
        self._lock = threading.Lock()
        self._seq = 0

    def start(self):
        self.running = True
        self._sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        self._sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        self._sock.bind(("0.0.0.0", self.port))
        self._sock.listen(32)
        self._sock.settimeout(1.0)
        threading.Thread(target=self._accept_loop, daemon=True, name="accept").start()

    def stop(self):
        self.running = False
        if self._sock:
            try:
                self._sock.close()
            except Exception:
                pass
        with self._lock:
            for h in list(self.clients.values()):
                h.stop()
            self.clients.clear()

    def _accept_loop(self):
        while self.running:
            try:
                conn, addr = self._sock.accept()
            except socket.timeout:
                continue
            except Exception:
                break
            conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            conn.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 1 << 20)
            with self._lock:
                self._seq += 1
                cid = f"CAM{self._seq:02d}"
                h = ClientHandler(conn, addr, cid)
                h.frame_received.connect(self.frame_received)
                h.disconnected.connect(self._on_disconnected)
                self.clients[cid] = h
                h.start()
            self.client_connected.emit(cid, f"{addr[0]}:{addr[1]}")

    def _on_disconnected(self, cid: str):
        with self._lock:
            self.clients.pop(cid, None)
        self.client_disconnected.emit(cid)


# ---------------------------------------------------------------------------
# UI widgets
# ---------------------------------------------------------------------------

class VideoPane(QLabel):
    def __init__(self, client_id: str):
        super().__init__()
        self.client_id = client_id
        self.setMinimumSize(320, 180)
        self.setSizePolicy(QSizePolicy.Expanding, QSizePolicy.Expanding)
        self.setAlignment(Qt.AlignCenter)
        self._set_idle()

    def _set_idle(self):
        self.setText(f"{self.client_id}\nConnecting…")
        self.setStyleSheet(
            "background:#111; border:1px solid #336; color:#88aacc; font-size:13px;"
        )

    def show_frame(self, jpeg: bytes, fps: float):
        arr = np.frombuffer(jpeg, np.uint8)
        img = cv2.imdecode(arr, cv2.IMREAD_COLOR)
        if img is None:
            return
        img = cv2.cvtColor(img, cv2.COLOR_BGR2RGB)
        cv2.putText(
            img, f"{self.client_id}  {fps:.0f} fps",
            (8, 28), cv2.FONT_HERSHEY_SIMPLEX, 0.80, (0, 220, 0), 2, cv2.LINE_AA,
        )
        h, w = img.shape[:2]
        qimg = QImage(img.data, w, h, w * 3, QImage.Format_RGB888)
        pix = QPixmap.fromImage(qimg).scaled(
            self.width(), self.height(),
            Qt.KeepAspectRatio, Qt.FastTransformation,
        )
        self.setPixmap(pix)
        self.setStyleSheet("background:#000; border:1px solid #336;")


# ---------------------------------------------------------------------------
# Main window
# ---------------------------------------------------------------------------

class MainWindow(QMainWindow):
    STYLE = """
        QMainWindow, QWidget { background:#0d1117; color:#c9d1d9; }
        QGroupBox {
            border:1px solid #30363d; border-radius:6px;
            margin-top:14px; padding-top:6px; color:#8b949e;
            font-size:11px;
        }
        QGroupBox::title { subcontrol-origin:margin; left:8px; }
        QPushButton {
            background:#21262d; color:#c9d1d9; border:1px solid #30363d;
            border-radius:6px; padding:6px 12px; font-weight:bold;
        }
        QPushButton:hover  { background:#30363d; }
        QPushButton:checked { background:#b91c1c; color:#fff; border-color:#b91c1c; }
        QSpinBox {
            background:#161b22; color:#c9d1d9; border:1px solid #30363d;
            border-radius:4px; padding:4px;
        }
        QLabel  { color:#c9d1d9; }
        QStatusBar { background:#161b22; color:#8b949e; font-size:11px; }
        QScrollArea { border:none; }
    """

    def __init__(self):
        super().__init__()
        self.setWindowTitle("CameraTrack Server")
        self.resize(1280, 720)
        self.setStyleSheet(self.STYLE)

        self.server: StreamServer | None = None
        self.video_panes: dict[str, VideoPane] = {}
        self.frame_queues: dict[str, Queue] = {}

        self._build_ui()
        self._refresh_timer = QTimer(self)
        self._refresh_timer.timeout.connect(self._render_frames)
        self._refresh_timer.start(16)  # ~60 Hz render loop

    # --- UI construction ---

    def _build_ui(self):
        root = QWidget()
        self.setCentralWidget(root)
        hbox = QHBoxLayout(root)
        hbox.setContentsMargins(8, 8, 8, 8)
        hbox.setSpacing(8)

        ctrl = self._build_control_panel()
        ctrl.setFixedWidth(190)
        hbox.addWidget(ctrl)

        self._scroll = QScrollArea()
        self._scroll.setWidgetResizable(True)
        self._grid_host = QWidget()
        self._grid = QGridLayout(self._grid_host)
        self._grid.setSpacing(4)
        self._scroll.setWidget(self._grid_host)
        hbox.addWidget(self._scroll, 1)

        self._status = QStatusBar()
        self.setStatusBar(self._status)
        self._status.showMessage("Server stopped.")

        self._show_placeholder()

    def _build_control_panel(self) -> QWidget:
        panel = QWidget()
        vbox = QVBoxLayout(panel)
        vbox.setContentsMargins(4, 4, 4, 4)
        vbox.setSpacing(6)

        title = QLabel("CameraTrack")
        title.setFont(QFont("Arial", 15, QFont.Bold))
        title.setAlignment(Qt.AlignCenter)
        title.setStyleSheet("color:#58a6ff; padding:6px 0;")
        vbox.addWidget(title)

        # Port setting
        grp = QGroupBox("Port")
        gl = QVBoxLayout(grp)
        self._port_spin = QSpinBox()
        self._port_spin.setRange(1024, 65535)
        self._port_spin.setValue(DEFAULT_PORT)
        gl.addWidget(self._port_spin)
        vbox.addWidget(grp)

        # Toggle button
        self._toggle_btn = QPushButton("▶  Start Server")
        self._toggle_btn.setCheckable(True)
        self._toggle_btn.setMinimumHeight(38)
        self._toggle_btn.clicked.connect(self._toggle)
        vbox.addWidget(self._toggle_btn)

        # Status info
        info_grp = QGroupBox("Network")
        il = QVBoxLayout(info_grp)
        self._ip_lbl = QLabel()
        self._ip_lbl.setWordWrap(True)
        self._ip_lbl.setAlignment(Qt.AlignCenter)
        self._ip_lbl.setStyleSheet("color:#58a6ff; font-size:12px;")
        il.addWidget(self._ip_lbl)
        self._cnt_lbl = QLabel("Clients: 0")
        self._cnt_lbl.setAlignment(Qt.AlignCenter)
        il.addWidget(self._cnt_lbl)
        vbox.addWidget(info_grp)

        # Client list
        cl_grp = QGroupBox("Clients")
        cl = QVBoxLayout(cl_grp)
        self._client_list_lbl = QLabel("(none)")
        self._client_list_lbl.setWordWrap(True)
        self._client_list_lbl.setAlignment(Qt.AlignTop | Qt.AlignLeft)
        self._client_list_lbl.setStyleSheet("font-family:monospace; font-size:12px;")
        cl.addWidget(self._client_list_lbl)
        vbox.addWidget(cl_grp)

        vbox.addStretch()
        self._refresh_ip()
        return panel

    # --- helpers ---

    def _refresh_ip(self):
        try:
            s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            s.connect(("8.8.8.8", 80))
            ip = s.getsockname()[0]
            s.close()
        except Exception:
            ip = "unknown"
        self._ip_lbl.setText(f"{ip}")

    def _show_placeholder(self):
        ph = QLabel("クライアント未接続\nサーバーを起動して Android アプリを接続してください")
        ph.setAlignment(Qt.AlignCenter)
        ph.setStyleSheet("color:#8b949e; font-size:13px;")
        self._grid.addWidget(ph, 0, 0)

    def _rebuild_grid(self):
        while self._grid.count():
            item = self._grid.takeAt(0)
            w = item.widget()
            if w:
                w.setParent(None)

        panes = list(self.video_panes.values())
        n = len(panes)
        if n == 0:
            self._show_placeholder()
            self._cnt_lbl.setText("Clients: 0")
            return

        cols = max(1, min(4, int(np.ceil(np.sqrt(n)))))
        for i, pane in enumerate(panes):
            r, c = divmod(i, cols)
            self._grid.addWidget(pane, r, c)

        self._cnt_lbl.setText(f"Clients: {n}")

    def _update_client_list(self):
        ids = list(self.video_panes.keys())
        self._client_list_lbl.setText("\n".join(ids) if ids else "(none)")

    # --- server control ---

    def _toggle(self, checked: bool):
        if checked:
            self._start_server()
        else:
            self._stop_server()

    def _start_server(self):
        port = self._port_spin.value()
        self.server = StreamServer(port)
        self.server.client_connected.connect(self._on_connected)
        self.server.client_disconnected.connect(self._on_disconnected)
        self.server.frame_received.connect(self._enqueue_frame)
        self.server.start()
        self._toggle_btn.setText("■  Stop Server")
        self._port_spin.setEnabled(False)
        self._refresh_ip()
        self._status.showMessage(f"Listening on :{port}")

    def _stop_server(self):
        if self.server:
            self.server.stop()
            self.server = None
        for cid in list(self.video_panes):
            self.video_panes.pop(cid).deleteLater()
        self.frame_queues.clear()
        self._toggle_btn.setText("▶  Start Server")
        self._port_spin.setEnabled(True)
        self._status.showMessage("Server stopped.")
        self._update_client_list()
        self._rebuild_grid()

    # --- slots ---

    def _on_connected(self, cid: str, addr: str):
        pane = VideoPane(cid)
        self.video_panes[cid] = pane
        self.frame_queues[cid] = Queue(maxsize=4)
        self._rebuild_grid()
        self._update_client_list()
        self._status.showMessage(f"{cid} connected from {addr}")

    def _on_disconnected(self, cid: str):
        pane = self.video_panes.pop(cid, None)
        if pane:
            pane.deleteLater()
        self.frame_queues.pop(cid, None)
        self._rebuild_grid()
        self._update_client_list()
        self._status.showMessage(f"{cid} disconnected.")

    def _enqueue_frame(self, cid: str, jpeg: bytes):
        q = self.frame_queues.get(cid)
        if q is None:
            return
        if q.full():
            try:
                q.get_nowait()
            except Empty:
                pass
        try:
            q.put_nowait(jpeg)
        except Exception:
            pass

    def _render_frames(self):
        for cid, q in list(self.frame_queues.items()):
            latest: bytes | None = None
            try:
                while True:
                    latest = q.get_nowait()
            except Empty:
                pass
            if latest is None:
                continue
            pane = self.video_panes.get(cid)
            if pane is None:
                continue
            fps = 0.0
            if self.server:
                h = self.server.clients.get(cid)
                if h:
                    fps = h.fps
            pane.show_frame(latest, fps)

    def closeEvent(self, event):
        self._stop_server()
        event.accept()


# ---------------------------------------------------------------------------
# Entry point
# ---------------------------------------------------------------------------

def main():
    app = QApplication(sys.argv)
    app.setStyle("Fusion")
    win = MainWindow()
    win.show()
    sys.exit(app.exec_())


if __name__ == "__main__":
    main()
