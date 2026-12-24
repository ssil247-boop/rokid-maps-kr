package com.rokid.hud.phone

/**
 * v0.71 (FB-04): **음성 제보 오디오 입력 점검** — 순수 계산.
 *
 * `error=7 (ERROR_NO_MATCH)` 음성을 듣지 못했습니다 제보가 계속되지만 `direct_audio` 는 정상 녹음돼
 * 저장되던 문제를 진단하기 위해 16kHz mono 16-bit PCM 의 RMS·무음 여부를 기록한다.
 *  - `silent=yes` → 마이크 입력이 사실상 무음(입력 소스·동시 캡처·권한 문제)
 *  - `silent=no` → 소리는 들어왔는데 STT 엔진이 못 알아들은 것(엔진·언어팩 문제)
 */
object VoiceAudioCheck {

    const val SAMPLE_RATE = 16_000
    /** 16-bit PCM RMS 가 이 값 이하면 무음으로 본다(약 −42dBFS) */
    const val SILENCE_RMS_THRESHOLD = 250

    /** 16-bit little-endian PCM 의 RMS(0..32767). 비었으면 0. */
    fun rms(pcm: ByteArray?): Int {
        if (pcm == null || pcm.size < 2) return 0
        val samples = minOf(pcm.size / 2, SAMPLE_RATE * 2)   // 앞쪽 최대 2초만 본다
        var sum = 0.0
        for (i in 0 until samples) {
            val lo = pcm[i * 2].toInt() and 0xFF
            val hi = pcm[i * 2 + 1].toInt()
            val s = (hi shl 8) or lo
            sum += s.toDouble() * s.toDouble()
        }
        return kotlin.math.sqrt(sum / samples).toInt()
    }

    fun isSilent(pcm: ByteArray?): Boolean = pcm == null || pcm.size < 3200 || rms(pcm) < SILENCE_RMS_THRESHOLD

    /** 피드백 note 에 붙일 한 줄 진단 문구. */
    fun describe(
        pcm: ByteArray?,
        sampleRate: Int = SAMPLE_RATE,
        source: String = "VOICE_RECOGNITION",
        permissionGranted: Boolean = true
    ): String {
        val bytes = pcm?.size ?: 0
        val r = rms(pcm)
        return "audio_src=$source sr=$sampleRate perm=${if (permissionGranted) "ok" else "denied"} " +
            "bytes=$bytes rms=$r silent=${if (isSilent(pcm)) "yes" else "no"}"
    }
}
