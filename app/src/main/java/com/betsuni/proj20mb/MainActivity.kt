package com.betsuni.proj20mb

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.betsuni.proj20mb.ui.CompressionScreen
import com.betsuni.proj20mb.ui.CompressionViewModel
import com.betsuni.proj20mb.ui.theme._20mbTheme

class MainActivity : ComponentActivity() {

    private val viewModel: CompressionViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.startCompression()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }

        setContent {
            _20mbTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()

                val videoPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.PickVisualMedia()
                ) { uri ->
                    if (uri != null) {
                        viewModel.loadVideo(uri)
                    }
                }

                CompressionScreen(
                    uiState = uiState,
                    onPickVideo = {
                        videoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                        )
                    },
                    onSelectPreset = viewModel::selectPreset,
                    onUpdateCustomSizeMb = viewModel::updateCustomSizeMb,
                    onUpdateCustomBitrateKbps = viewModel::updateCustomBitrateKbps,
                    onSelectVideoCodec = viewModel::selectVideoCodec,
                    onSelectAudioMode = viewModel::selectAudioMode,
                    onUpdateAudioBitrateKbps = viewModel::updateAudioBitrateKbps,
                    onSelectScalingFilter = viewModel::selectScalingFilter,
                    onSelectHdrHandling = viewModel::selectHdrHandling,
                    onSelectEncoderPreference = viewModel::selectEncoderPreference,
                    onUpdateSafetyMargin = viewModel::updateSafetyMargin,
                    onUpdateResolutionBpp = viewModel::updateResolutionBpp,
                    onSelectMaxResolution = viewModel::selectMaxResolution,
                    onSetPreferTenBit = viewModel::setPreferTenBit,
                    onSetDownshiftFps = viewModel::setDownshiftFps,
                    onSetAutoRetry = viewModel::setAutoRetry,
                    onSetPreserveMetadata = viewModel::setPreserveMetadata,
                    onSetShowDebugLog = viewModel::setShowDebugLog,
                    onStartCompression = ::startCompressionWithNotificationCheck,
                    onCancelCompression = viewModel::cancelCompression,
                    onResetToConfigure = viewModel::resetToConfigure,
                    onClearVideo = viewModel::clearVideo,
                    onShareOutput = viewModel::shareOutput,
                    onSaveOutput = viewModel::saveOutputToGallery,
                    onSaveDebugLog = viewModel::saveDebugLog
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun startCompressionWithNotificationCheck() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        viewModel.startCompression()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val type = intent.type ?: return
        if (!type.startsWith("video/")) return

        val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (streamUri != null) {
            viewModel.loadVideo(streamUri)
        }
    }
}
