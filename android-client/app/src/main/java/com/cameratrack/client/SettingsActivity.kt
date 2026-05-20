package com.cameratrack.client

import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.cameratrack.client.databinding.ActivitySettingsBinding

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    private val fpsList = listOf(15, 30, 60)
    private val qualityList = listOf(
        "Low (50)"  to 50,
        "Medium (70)" to 70,
        "High (85)" to 85,
        "Max (95)"  to 95,
    )
    private val resolutionList = listOf(
        "1920×1080 (FHD)" to "1920x1080",
        "1280×720 (HD)"   to "1280x720",
        "640×480 (VGA)"   to "640x480",
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupSpinners()
        loadCurrent()

        binding.btnSave.setOnClickListener { save() }
        binding.btnCancel.setOnClickListener { finish() }
    }

    private fun setupSpinners() {
        binding.spinnerFps.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item,
            fpsList.map { "$it fps" }
        ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

        binding.spinnerQuality.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item,
            qualityList.map { it.first }
        ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

        binding.spinnerResolution.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item,
            resolutionList.map { it.first }
        ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
    }

    private fun loadCurrent() {
        val s = StreamSettings.load(this)
        binding.etServerIp.setText(s.serverIp)
        binding.etServerPort.setText(s.serverPort.toString())
        binding.spinnerFps.setSelection(fpsList.indexOf(s.fps).coerceAtLeast(0))
        val qi = qualityList.indexOfFirst { it.second == s.jpegQuality }
        binding.spinnerQuality.setSelection(qi.coerceAtLeast(0))
        val ri = resolutionList.indexOfFirst { it.second == "${s.width}x${s.height}" }
        binding.spinnerResolution.setSelection(ri.coerceAtLeast(0))
    }

    private fun save() {
        val ip = binding.etServerIp.text.toString().trim()
        val portStr = binding.etServerPort.text.toString().trim()

        if (ip.isEmpty()) {
            Toast.makeText(this, "Enter server IP", Toast.LENGTH_SHORT).show()
            return
        }
        val port = portStr.toIntOrNull()
        if (port == null || port !in 1024..65535) {
            Toast.makeText(this, "Invalid port (1024–65535)", Toast.LENGTH_SHORT).show()
            return
        }

        val fps = fpsList[binding.spinnerFps.selectedItemPosition]
        val quality = qualityList[binding.spinnerQuality.selectedItemPosition].second
        val resolution = resolutionList[binding.spinnerResolution.selectedItemPosition].second

        StreamSettings.save(this, ip, port, fps, quality, resolution)
        Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show()
        finish()
    }
}
