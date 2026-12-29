package com.metrolist.shared.ui.components

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.meld.youtube.playAnotherCopy
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.playback_error_track_unavailable
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.ui.playback.PlaybackController
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import org.jetbrains.compose.resources.getString

object UnavailableSongTaps {
    internal val taps = MutableSharedFlow<YTItem>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    fun tapped(item: YTItem) {
        taps.tryEmit(item)
    }
}

@Composable
fun UnavailableSongSnackbar(
    snackbarHostState: SnackbarHostState,
    playback: PlaybackController,
) {
    LaunchedEffect(snackbarHostState, playback) {
        UnavailableSongTaps.taps.collectLatest { item ->
            if (!playAnotherCopy(item, playback)) snackbarHostState.showSnackbar(getString(Res.string.playback_error_track_unavailable))
        }
    }
}
