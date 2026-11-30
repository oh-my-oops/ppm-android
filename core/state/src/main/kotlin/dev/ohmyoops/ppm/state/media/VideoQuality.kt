package dev.ohmyoops.ppm.state.media

import dev.ohmyoops.ppm.client.KeyValueStore

/**
 * Which copy of a video plays (`VideoQuality`, src/shared/card-files.ts): the file as it is, or the
 * smooth one (~4 Mbit/s at the same resolution) for a link that cannot carry the original.
 */
enum class VideoQuality(val wire: String) { ORIGINAL("original"), SMOOTH("smooth") }

/** Where this device keeps its choice (`video-quality-pref.ts`'s key). */
const val VIDEO_QUALITY_KEY = "ppm-video-quality"

/**
 * `readVideoQuality`: what this device chose last, remembered here and never synced (a phone on mobile
 * data and a tablet on the LAN want different answers). Until it chooses, a phone starts on Smooth and
 * a tablet on Original, as the web's phone and desktop do.
 */
fun readVideoQuality(store: KeyValueStore?, mobile: Boolean): VideoQuality =
    VideoQuality.entries.firstOrNull { it.wire == store?.get(VIDEO_QUALITY_KEY) }
        ?: if (mobile) VideoQuality.SMOOTH else VideoQuality.ORIGINAL

/** `writeVideoQuality`. */
fun writeVideoQuality(store: KeyValueStore?, quality: VideoQuality) {
    store?.put(VIDEO_QUALITY_KEY, quality.wire)
}

/** What the Original / Smooth toggle shows: the chosen half, and Smooth as being prepared (not pressable). */
data class QualityToggleState(val value: VideoQuality, val smoothPending: Boolean)

/**
 * Whether Smooth is known to exist for a project or host file (`NativeWithSmooth`'s probe): not asked
 * yet, being asked, there (the server can transcode it), or not (no ffmpeg, or the probe failed).
 */
enum class SmoothProbe { NOT_ASKED, PENDING, READY, UNAVAILABLE }

/**
 * The File Explorer's toggle (`video-preview.tsx`): only on a video the device plays itself, and gone
 * once the server is found unable to make Smooth (no ffmpeg) or the file needed ffmpeg anyway (HEVC in
 * a .mov, which plays transcoded with no choice, as the web's transcode player does). A card file's
 * toggle is [cardFileQualityToggle]'s.
 */
fun explorerQualityToggle(state: MediaPlaybackState): QualityToggleState? {
    val source = state.source ?: return null
    if (source.kind != MediaKind.VIDEO || source.cardFileId != null || !isNativeVideoPath(source.path)) return null
    if (state.nativeFallback || state.smoothProbe == SmoothProbe.UNAVAILABLE) return null
    val value = if (state.smooth) VideoQuality.SMOOTH else VideoQuality.ORIGINAL
    return QualityToggleState(value, smoothPending = state.smooth && state.smoothProbe == SmoothProbe.PENDING)
}

/** Containers a device plays itself (`NATIVE_CONTAINERS`); anything else goes through ffmpeg. */
private val NATIVE_CONTAINERS = setOf("mp4", "m4v", "webm", "ogg", "ogv", "mov")

fun isNativeVideoPath(path: String): Boolean {
    val name = path.substringAfterLast('/').substringAfterLast('\\')
    val dot = name.lastIndexOf('.')
    return dot > 0 && name.substring(dot + 1).lowercase() in NATIVE_CONTAINERS
}
