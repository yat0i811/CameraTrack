package com.cameratrack.client

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.os.Bundle
import android.view.TextureView
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.cameratrack.client.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var streamer: CameraStreamer? = null
    private var streaming = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.btnToggle.setOnClickListener {
            if (streaming) stopStreaming() else startStreamingIfPermitted()
        }

        binding.textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean = true
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    override fun onResume() {
        super.onResume()
        val s = StreamSettings.load(this)
        binding.tvServerInfo.text = "${s.serverIp}:${s.serverPort}  ${s.width}×${s.height}  ${s.fps}fps  Q${s.jpegQuality}"
    }

    override fun onPause() {
        super.onPause()
        stopStreaming()
    }

    private fun startStreamingIfPermitted() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), RC_CAMERA)
        } else {
            startStreaming()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == RC_CAMERA &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            startStreaming()
        } else {
            Toast.makeText(this, "Camera permission required", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startStreaming() {
        val st = binding.textureView.surfaceTexture ?: run {
            Toast.makeText(this, "Preview not ready", Toast.LENGTH_SHORT).show()
            return
        }
        val settings = StreamSettings.load(this)
        st.setDefaultBufferSize(settings.width, settings.height)
        val surface = android.view.Surface(st)

        streamer = CameraStreamer(
            context = this,
            settings = settings,
            previewSurface = surface,
            onStatusChange = { msg ->
                runOnUiThread { binding.tvStatus.text = msg }
            }
        )
        streamer!!.start()
        streaming = true
        binding.btnToggle.text = "■ STOP"
        binding.btnToggle.setBackgroundColor(
            ContextCompat.getColor(this, android.R.color.holo_red_dark)
        )
        binding.tvStatus.text = "Starting…"
    }

    private fun stopStreaming() {
        streamer?.stop()
        streamer = null
        streaming = false
        binding.btnToggle.text = "▶ START"
        binding.btnToggle.setBackgroundColor(
            ContextCompat.getColor(this, android.R.color.holo_green_dark)
        )
        binding.tvStatus.text = "Stopped"
    }

    companion object {
        private const val RC_CAMERA = 1001
    }
}
