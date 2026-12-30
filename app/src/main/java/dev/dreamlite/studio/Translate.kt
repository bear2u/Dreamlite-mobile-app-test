package dev.dreamlite.studio

import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.TimeUnit

/** 모델이 영어만 알아들어서 한국어 문장을 폰 안에서 영어로 바꾼다. 첫 실행 때만 번역 모델(약 30MB)을 받는다. */
object KoEn {
    private val t by lazy { Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(TranslateLanguage.KOREAN).setTargetLanguage(TranslateLanguage.ENGLISH).build()) }
    /** 예시 문장은 번역기에 맡기지 않고 직접 쓴 영어를 쓴다. */
    val MAKE = linkedMapOf(
        "밤 숲에서 등불을 든 은발 소녀, 애니메이션" to "An anime illustration of a girl with short silver hair holding a glowing lantern in a night forest, fireflies.",
        "안개 낀 산과 호수의 새벽 사진" to "A photo of a misty mountain lake at dawn, snowy peaks reflected in still water.",
        "대리석 위의 검은 헤드폰, 제품 사진" to "Product photo of black over-ear headphones on white marble blocks, soft studio light.",
    )
    val EDIT = linkedMapOf("안경을 지워줘" to "Remove the glasses.", "웃는 얼굴로 바꿔줘" to "Make the person smile.", "수채화 그림으로 바꿔줘" to "Turn this photo into a watercolor painting.")
    val SKETCH = linkedMapOf(
        "그린 고양이를 진짜 고양이로 바꿔줘" to "Turn the drawn cat into a real orange tabby cat.",
        "그린 케이크를 진짜 케이크로 바꿔줘" to "Turn the drawn sketch into a real strawberry cream cake.",
    )
    fun known(s: String) = MAKE[s] ?: EDIT[s] ?: SKETCH[s]
    fun isKorean(s: String) = s.any { it in '가'..'힣' || it in 'ㄱ'..'ㅣ' }
    fun prepare() { Tasks.await(t.downloadModelIfNeeded(DownloadConditions.Builder().build()), 3, TimeUnit.MINUTES) }
    fun toEnglish(s: String): String { prepare(); return Tasks.await(t.translate(s), 30, TimeUnit.SECONDS) }
}
