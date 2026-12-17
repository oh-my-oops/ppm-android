package dev.ohmyoops.ppm.state.assistant

import dev.ohmyoops.ppm.protocol.CARD_FILE_THUMBNAIL_BYTES
import dev.ohmyoops.ppm.protocol.CardFile
import dev.ohmyoops.ppm.protocol.CardFileInfo
import dev.ohmyoops.ppm.protocol.CardFileKind
import dev.ohmyoops.ppm.protocol.CardFileSmoothState
import dev.ohmyoops.ppm.protocol.formatCardFileSize
import dev.ohmyoops.ppm.state.media.QualityToggleState
import dev.ohmyoops.ppm.state.media.VideoQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/*
 * What a report card's files row and the full-screen file viewer decide (`card-files.tsx`,
 * `card-file-viewer.tsx`), kept apart from drawing so it is tested without a screen.
 */

/** The row's Open button: Play for a video, View for a PDF, Open for a picture or audio; none for a download-only file. */
fun cardFileOpenLabel(kind: CardFileKind): String? = when (kind) {
    CardFileKind.VIDEO -> "Play"
    CardFileKind.PDF -> "View"
    CardFileKind.IMAGE, CardFileKind.AUDIO -> "Open"
    CardFileKind.OTHER -> null
}

/** A picture this small also shows a thumbnail on the card; a larger one waits for Open. */
fun cardFileShowsThumbnail(file: CardFile): Boolean = file.kind == CardFileKind.IMAGE && file.size <= CARD_FILE_THUMBNAIL_BYTES

/** An audio file shows an inline player under its row on the card (ppm/187). */
fun cardFileShowsAudioPlayer(file: CardFile): Boolean = file.kind == CardFileKind.AUDIO

/**
 * The largest picture the viewer reads whole to show (the web shows any; a phone's memory does not
 * stretch that far): a larger one is offered as a download.
 */
const val CARD_FILE_IMAGE_VIEW_MAX_BYTES = 64L * 1024 * 1024

/** The copy that plays (`playing`): Smooth only once it exists; until then the original. */
fun cardFilePlaying(quality: VideoQuality, smooth: CardFileSmoothState): VideoQuality =
    if (quality == VideoQuality.SMOOTH && smooth == CardFileSmoothState.READY) VideoQuality.SMOOTH else VideoQuality.ORIGINAL

/** The viewer's Original / Smooth: on a video that has (or is getting) a smooth copy, at what this device chose. */
fun cardFileQualityToggle(file: CardFile, smooth: CardFileSmoothState, quality: VideoQuality): QualityToggleState? =
    if (file.kind != CardFileKind.VIDEO || smooth == CardFileSmoothState.NONE) null
    else QualityToggleState(quality, smoothPending = smooth == CardFileSmoothState.PENDING)

/** The line under the viewer's title: which copy is on screen. */
fun cardFileSubtitle(file: CardFile, playing: VideoQuality): String =
    if (playing == VideoQuality.SMOOTH) "Smooth copy, about 4 Mbit/s"
    else "${formatCardFileSize(file.size)} · original, as the manager attached it"

/** What the viewer shows while it reads a file's details. */
sealed interface CardFileViewState {
    data object Loading : CardFileViewState
    data class Failed(val message: String) : CardFileViewState
    data class Ready(val file: CardFile, val smooth: CardFileSmoothState) : CardFileViewState
}

/** How often the viewer asks again while a video's smooth copy is being made. */
const val CARD_FILE_SMOOTH_POLL_MS = 5_000L

/**
 * The viewer's reading of `/info`: loading, then the file, then (while its smooth copy is being made)
 * the same file again every [pollMs] until the copy is ready or known not to come. A failure of the
 * first read is the viewer's error; a later one just stops asking, as the web's does.
 */
fun cardFileViewStates(load: suspend () -> CardFileInfo, pollMs: Long = CARD_FILE_SMOOTH_POLL_MS): Flow<CardFileViewState> = flow {
    emit(CardFileViewState.Loading)
    val first = try { load() } catch (e: CancellationException) { throw e } catch (e: Exception) {
        emit(CardFileViewState.Failed(e.message?.takeIf { it.isNotBlank() } ?: "This file could not be opened"))
        return@flow
    }
    emit(CardFileViewState.Ready(first.file, first.smooth))
    var smooth = first.smooth
    while (smooth == CardFileSmoothState.PENDING) {
        delay(pollMs)
        smooth = try { load().smooth } catch (e: CancellationException) { throw e } catch (_: Exception) { return@flow }
        emit(CardFileViewState.Ready(first.file, smooth))
    }
}
