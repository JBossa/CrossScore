package dev.logros.ui.media

import io.github.kdroidfilter.composemediaplayer.VideoPlayerState
import io.github.kdroidfilter.composemediaplayer.createVideoPlayerState

internal actual fun createBackgroundVideoPlayer(): VideoPlayerState =
    createVideoPlayerState(audioMode = BackgroundAudioMode)

// ExoPlayer se suelta en el hilo principal, que es donde corre la composición.
internal actual fun releaseBackgroundVideoPlayer(state: VideoPlayerState) = state.dispose()
