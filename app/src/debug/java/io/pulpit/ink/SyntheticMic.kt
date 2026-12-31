package io.pulpit.ink

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.util.Log
import io.pulpit.ink.ui.audio.SermonRecorder
import java.io.File
import java.io.RandomAccessFile

/**
 * 시험판에만 들어간다. 앱 저장소에 `voice.pcm`(44.1kHz, 한 채널, 16비트)이 있으면 마이크 소리 대신 그것을 되풀이해 녹음한다.
 * 실제 사람의 목소리를 남기지 않고 녹음부터 전사까지를 기기에서 확인하려고 둔다.
 */
class SyntheticMic : ContentProvider() {
    override fun onCreate(): Boolean {
        val file = File(context!!.filesDir, "voice.pcm")
        if (!file.isFile || file.length() < 44_100) return true
        val source = RandomAccessFile(file, "r"); var bytes = ByteArray(0)
        SermonRecorder.synthetic = { chunk, count ->
            if (bytes.size < count * 2) bytes = ByteArray(count * 2)
            if (source.filePointer + count * 2 > source.length()) source.seek(0)
            source.readFully(bytes, 0, count * 2)
            for (i in 0 until count) chunk[i] = ((bytes[i * 2].toInt() and 255) or (bytes[i * 2 + 1].toInt() shl 8)).toShort()
        }
        Log.i("SyntheticMic", "마이크 대신 voice.pcm을 녹음한다")
        return true
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}
