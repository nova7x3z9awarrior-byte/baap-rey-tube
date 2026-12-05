package com.aistudio.newtube.player

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.annotation.DrawableRes
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.aistudio.newtube.R

data class PipActionSpec(
    val action: String,
    val requestCode: Int,
    @DrawableRes val iconRes: Int,
    val title: String
)

/**
 * Manages system Picture-in-Picture params, RemoteActions (Previous, Play/Pause, Next),
 * safe aspect-ratio clamping, sourceRectHint, and non-exported BroadcastReceiver lifecycle.
 */
class SystemPipBridge(
    private val activity: Activity,
    private val playbackManager: PlaybackManager
) {
    private var isRegistered = false
    private val actionPrevious = "${activity.packageName}.PIP_PREVIOUS"
    private val actionPlayPause = "${activity.packageName}.PIP_PLAY_PAUSE"
    private val actionNext = "${activity.packageName}.PIP_NEXT"

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (!playbackManager.uiState.value.hasActiveSession) return
            when (action) {
                actionPrevious -> playbackManager.playPrevious()
                actionPlayPause -> playbackManager.togglePlayPause()
                actionNext -> playbackManager.playNext()
            }
        }
    }

    fun register() {
        if (isRegistered || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val filter = IntentFilter().apply {
            addAction(actionPrevious)
            addAction(actionPlayPause)
            addAction(actionNext)
        }
        ContextCompat.registerReceiver(
            activity,
            pipReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isRegistered = true
    }

    fun unregister() {
        if (!isRegistered) return
        runCatching { activity.unregisterReceiver(pipReceiver) }
        isRegistered = false
    }

    fun updatePipParams(state: PlayerUiState, sourceRectHint: Rect?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            val params = buildPipParams(
                isPlaying = state.isPlaying,
                aspectRatioFloat = state.videoAspectRatio,
                sourceRectHint = sourceRectHint,
                autoEnterEnabled = state.hasActiveSession &&
                    state.isPlaying &&
                    state.isPlayerExpanded &&
                    !state.isAudioOnlyMode
            )
            activity.setPictureInPictureParams(params)
        }
    }

    fun tryEnterPip(state: PlayerUiState, sourceRectHint: Rect?): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        if (!state.hasActiveSession || state.isAudioOnlyMode) return false
        return runCatching {
            val params = buildPipParams(
                isPlaying = state.isPlaying,
                aspectRatioFloat = state.videoAspectRatio,
                sourceRectHint = sourceRectHint,
                autoEnterEnabled = state.isPlaying && state.isPlayerExpanded
            )
            activity.enterPictureInPictureMode(params)
        }.getOrDefault(false)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPipParams(
        isPlaying: Boolean,
        aspectRatioFloat: Float,
        sourceRectHint: Rect?,
        autoEnterEnabled: Boolean
    ): PictureInPictureParams {
        val maxActions = runCatching { activity.maxNumPictureInPictureActions }.getOrDefault(3)
        val specs = buildActionSpecs(
            isPlaying = isPlaying,
            maxActions = maxActions,
            actionPrevious = actionPrevious,
            actionPlayPause = actionPlayPause,
            actionNext = actionNext
        )
        val actions = specs.map { spec ->
            val intent = Intent(spec.action).setPackage(activity.packageName)
            val pendingIntent = PendingIntent.getBroadcast(
                activity,
                spec.requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            RemoteAction(
                Icon.createWithResource(activity, spec.iconRes),
                spec.title,
                spec.title,
                pendingIntent
            )
        }

        val rational = clampAspectRatio(aspectRatioFloat)
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(rational)
            .setActions(actions)

        if (sourceRectHint != null && !sourceRectHint.isEmpty && sourceRectHint.width() > 0 && sourceRectHint.height() > 0) {
            builder.setSourceRectHint(sourceRectHint)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnterEnabled)
            builder.setSeamlessResizeEnabled(true)
        }

        return builder.build()
    }

    companion object {
        // Android enforces aspect ratios roughly between 1:2.39 and 2.39:1 for PiP windows
        private const val MIN_PIP_RATIO = 0.45f
        private const val MAX_PIP_RATIO = 2.35f

        fun clampAspectRatio(rawRatio: Float): Rational {
            val safe = if (rawRatio.isNaN() || rawRatio <= 0f) 16f / 9f else rawRatio
            val clamped = safe.coerceIn(MIN_PIP_RATIO, MAX_PIP_RATIO)
            val width = (clamped * 1000f).toInt().coerceAtLeast(100)
            return Rational(width, 1000)
        }

        fun buildActionSpecs(
            isPlaying: Boolean,
            maxActions: Int,
            actionPrevious: String = "PIP_PREVIOUS",
            actionPlayPause: String = "PIP_PLAY_PAUSE",
            actionNext: String = "PIP_NEXT"
        ): List<PipActionSpec> {
            val playPause = PipActionSpec(
                action = actionPlayPause,
                requestCode = 102,
                iconRes = if (isPlaying) R.drawable.ic_pip_pause else R.drawable.ic_pip_play,
                title = if (isPlaying) "Pause" else "Play"
            )
            val prev = PipActionSpec(
                action = actionPrevious,
                requestCode = 101,
                iconRes = R.drawable.ic_pip_previous,
                title = "Previous"
            )
            val next = PipActionSpec(
                action = actionNext,
                requestCode = 103,
                iconRes = R.drawable.ic_pip_next,
                title = "Next"
            )
            return when {
                maxActions <= 0 -> emptyList()
                maxActions == 1 -> listOf(playPause)
                maxActions == 2 -> listOf(playPause, next)
                else -> listOf(prev, playPause, next)
            }
        }
    }
}
