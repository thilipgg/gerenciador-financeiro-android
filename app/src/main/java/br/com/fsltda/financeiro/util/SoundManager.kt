package br.com.fsltda.financeiro.util

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import br.com.fsltda.financeiro.R

class SoundManager(context: Context) {

    private val soundPool: SoundPool
    private val successSoundId: Int
    private val deleteSoundId: Int
    private val selectionSoundId: Int

    @Volatile
    var enabled: Boolean = true

    init {
        val appCtx = context.applicationContext
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        soundPool = SoundPool.Builder()
            .setMaxStreams(3)
            .setAudioAttributes(attrs)
            .build()

        successSoundId = soundPool.load(appCtx, R.raw.correct, 1)
        deleteSoundId = soundPool.load(appCtx, R.raw.exclusao, 1)
        selectionSoundId = soundPool.load(appCtx, R.raw.ui_selection, 1)
    }

    fun playSuccess() {
        if (enabled) soundPool.play(successSoundId, 0.75f, 0.75f, 1, 0, 1f)
    }

    fun playDelete() {
        if (enabled) soundPool.play(deleteSoundId, 0.8f, 0.8f, 1, 0, 1f)
    }

    fun playClick() {
        if (enabled) soundPool.play(selectionSoundId, 0.55f, 0.55f, 1, 0, 1f)
    }

    fun release() {
        runCatching { soundPool.release() }
    }
}
