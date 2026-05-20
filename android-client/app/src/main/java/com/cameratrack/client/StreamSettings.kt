package com.cameratrack.client

import android.content.Context
import android.content.SharedPreferences

data class StreamSettings(
    val serverIp: String,
    val serverPort: Int,
    val fps: Int,
    val jpegQuality: Int,
    val width: Int,
    val height: Int,
) {
    companion object {
        private const val PREFS = "cameratrack_prefs"
        private const val KEY_IP = "server_ip"
        private const val KEY_PORT = "server_port"
        private const val KEY_FPS = "fps"
        private const val KEY_QUALITY = "quality"
        private const val KEY_RESOLUTION = "resolution"

        fun load(ctx: Context): StreamSettings {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val res = p.getString(KEY_RESOLUTION, "1920x1080")!!.split("x")
            return StreamSettings(
                serverIp = p.getString(KEY_IP, "192.168.1.100")!!,
                serverPort = p.getInt(KEY_PORT, 9999),
                fps = p.getInt(KEY_FPS, 60),
                jpegQuality = p.getInt(KEY_QUALITY, 80),
                width = res[0].toInt(),
                height = res[1].toInt(),
            )
        }

        fun save(
            ctx: Context,
            serverIp: String,
            serverPort: Int,
            fps: Int,
            jpegQuality: Int,
            resolution: String,
        ) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
                putString(KEY_IP, serverIp)
                putInt(KEY_PORT, serverPort)
                putInt(KEY_FPS, fps)
                putInt(KEY_QUALITY, jpegQuality)
                putString(KEY_RESOLUTION, resolution)
                apply()
            }
        }
    }
}
