package dev.ohmyoops.ppm.protocol.webbrowser

/*
 * Binary messages server → viewer (`src/shared/web-browser-binary-frames.ts`): a 12-byte header,
 * then the payload.
 *
 *   byte 0      kind (1 = JPEG picture, 2 = PCM sound)
 *   bytes 1–4   seq (uint32, little endian): the number the viewer acks a picture with
 *   bytes 5–6   picture: CSS width the page was laid out at / sound: sample rate / 10
 *   bytes 7–8   picture: CSS height / sound: channel count
 *   bytes 9–11  reserved, zero
 *
 * Sound is signed 16-bit little-endian PCM, interleaved.
 */

const val WEB_BROWSER_FRAME_HEADER_BYTES = 12
const val FRAME_KIND_JPEG = 1
const val FRAME_KIND_PCM = 2

sealed interface WebBrowserFrame {
    val seq: Long

    /** [payload] is the JPEG, from [offset] for [length] bytes of the message it arrived in (no copy). */
    class Picture(override val seq: Long, val cssWidth: Int, val cssHeight: Int, val payload: ByteArray, val offset: Int, val length: Int) : WebBrowserFrame

    /** Signed 16-bit little-endian PCM, interleaved, at [offset] for [length] bytes of [payload]. */
    class Sound(override val seq: Long, val sampleRate: Int, val channels: Int, val payload: ByteArray, val offset: Int, val length: Int) : WebBrowserFrame
}

private fun u16(b: ByteArray, at: Int): Int = (b[at].toInt() and 0xff) or ((b[at + 1].toInt() and 0xff) shl 8)

private fun u32(b: ByteArray, at: Int): Long =
    (u16(b, at).toLong()) or (u16(b, at + 2).toLong() shl 16)

/** A binary message as a frame, or null when it is too short or of an unknown kind. */
fun decodeWebBrowserFrame(bytes: ByteArray): WebBrowserFrame? {
    if (bytes.size < WEB_BROWSER_FRAME_HEADER_BYTES) return null
    val kind = bytes[0].toInt() and 0xff
    val seq = u32(bytes, 1)
    val a = u16(bytes, 5)
    val b = u16(bytes, 7)
    val len = bytes.size - WEB_BROWSER_FRAME_HEADER_BYTES
    return when (kind) {
        FRAME_KIND_JPEG -> WebBrowserFrame.Picture(seq, a, b, bytes, WEB_BROWSER_FRAME_HEADER_BYTES, len)
        FRAME_KIND_PCM -> WebBrowserFrame.Sound(seq, a * 10, b, bytes, WEB_BROWSER_FRAME_HEADER_BYTES, len)
        else -> null
    }
}

private fun header(kind: Int, seq: Long, a: Int, b: Int, payload: ByteArray): ByteArray {
    val out = ByteArray(WEB_BROWSER_FRAME_HEADER_BYTES + payload.size)
    out[0] = kind.toByte()
    val s = seq and 0xffffffffL
    for (i in 0 until 4) out[1 + i] = (s shr (8 * i)).toByte()
    val ca = a.coerceIn(0, 0xffff)
    val cb = b.coerceIn(0, 0xffff)
    out[5] = ca.toByte(); out[6] = (ca shr 8).toByte()
    out[7] = cb.toByte(); out[8] = (cb shr 8).toByte()
    payload.copyInto(out, WEB_BROWSER_FRAME_HEADER_BYTES)
    return out
}

/** `encodePictureFrame`: what the server sends; used by tests and fakes. */
fun encodeWebBrowserPicture(seq: Long, cssWidth: Int, cssHeight: Int, jpeg: ByteArray): ByteArray =
    header(FRAME_KIND_JPEG, seq, cssWidth, cssHeight, jpeg)

/** `encodeSoundFrame`. */
fun encodeWebBrowserSound(seq: Long, sampleRate: Int, channels: Int, pcm: ByteArray): ByteArray =
    header(FRAME_KIND_PCM, seq, Math.round(sampleRate / 10.0).toInt(), channels, pcm)
