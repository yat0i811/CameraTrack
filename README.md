# CameraTrack

ローカルネットワーク上で複数の Android カメラをリアルタイムに PC へ低遅延ストリーミングするシステムです。

## 構成

```
server/            — Python (PyQt5) サーバーアプリ
android-client/    — Android (Kotlin) クライアントアプリ
```

## プロトコル

TCP 上の独自フレーム形式:

```
[STRM: 4 bytes][FrameSize: uint32 BE][JPEG data: FrameSize bytes]
```

- TCP_NODELAY 有効（遅延ゼロ）
- クライアント側でキューが溢れた場合、古いフレームを破棄して最新フレームを優先
- サーバー側も最新フレームのみ描画（バッファドレイン方式）

---

## サーバー (PC) セットアップ

### 必要環境
- Python 3.10+
- Windows / macOS / Linux

### 初回セットアップ（仮想環境）

**Windows (PowerShell)**:
```powershell
cd server
.\setup.ps1
```

**macOS / Linux**:
```bash
cd server
./setup.sh
```

スクリプトが `server/.venv/` に仮想環境を作成し、依存ライブラリをインストールします。

### 起動

**Windows (PowerShell)**:
```powershell
cd server
.\start.ps1
```

**macOS / Linux**:
```bash
cd server
./start.sh
```

1. 「▶ Start Server」ボタンを押す（ポートは変更可、デフォルト 9999）
2. 表示されているサーバー IP を Android クライアントに入力する
3. Android から接続すると自動的にグリッドに映像が追加される

> **手動で操作する場合**
> ```powershell
> # Windows
> .venv\Scripts\Activate.ps1
> python server.py
> ```
> ```bash
> # macOS / Linux
> source .venv/bin/activate
> python server.py
> ```

---

## Android クライアントセットアップ

### 必要環境
- Android Studio Hedgehog (2023.1.1) 以降
- Android 6.0 (API 23) 以上のデバイス

### ビルド

1. Android Studio で `android-client/` フォルダを開く
2. Gradle sync を実行
3. デバイスへインストール（USB デバッグ or Wi-Fi ADB）

### 使い方

1. ⚙ Settings から以下を設定:
   - **Server IP**: サーバー PC の IP（例: `192.168.1.10`）
   - **Server Port**: `9999`（サーバーと合わせる）
   - **FPS**: 15 / 30 / 60（デフォルト: 60）
   - **Quality**: Low(50) / Medium(70) / High(85) / Max(95)（デフォルト: Medium相当 80 → High 85）
   - **Resolution**: VGA / HD(720p) / FHD(1080p)（デフォルト: FHD）
2. 「▶ START」を押すとカメラが起動しストリーミング開始
3. ステータスバーに接続状態が表示される
4. 接続が切れると自動で再接続を試みる

---

## 帯域の目安

| 解像度 | FPS | Quality | 推定帯域/端末 |
|--------|-----|---------|--------------|
| FHD    | 60  | High    | ~15 Mbps     |
| FHD    | 30  | High    | ~8 Mbps      |
| HD     | 60  | High    | ~8 Mbps      |
| HD     | 30  | Medium  | ~3 Mbps      |

ローカル 1 Gbps ネットワークなら 10 台以上の同時接続を想定内。

---

## 注意

- カメラが指定 FPS をサポートしていない場合、利用可能な最大 FPS にクランプされます。
- スマートフォンをランドスケープに固定しているため、縦向きで起動すると回転します。
