package com.jplee.bizcard.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.model.OcrLine
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * 실제 ML Kit 한국어·중국어 인식기로 2단계(줄별 한자 후보)를 확인하는 기기 테스트(v1.1). 가상 데이터만 써요.
 * 실행: gradle-locked.ps1 connectedDebugAndroidTest (에뮬레이터/기기 필요, Checker 담당).
 *
 * 가장 중요한 약속: 2단계는 한국어 줄 글자를 절대 바꾸지 않고 후보([OcrLine.alternatives])만 붙여요(Checker#4 D1·D5).
 * - normalCard…: 한자 없는 명함은 2단계를 돌려도 한국어 줄 글자·좌표·순서·원문이 1단계(=OcrEngine.recognize)와 같아요.
 * - hanjaAddress…: 한자 주소 명함은 한국어 글자는 그대로이고, 후보에 중국어 인식기가 읽은 한자(特別市·江南區 등)가 들어와요.
 *   실패하면 logcat "BizCardScanTest"(후보 글자, 가상 데이터)와 "BizCardScan"(숫자 집계)을 봐요.
 * - twoStageReader…: 파서가 후보를 원하면 [TwoStageReader]가 실제 엔진으로 2단계까지 돌고 원문은 한국어 결과예요.
 */
@RunWith(AndroidJUnit4::class)
class HanjaAlternativesDeviceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val engine = MlKitOcrEngine(context)
    private val files = mutableListOf<File>()

    @After
    fun tearDown() {
        files.forEach { it.delete() }
    }

    /** 흰 바탕에 줄마다 글자를 그린 명함 크기 이미지(PNG)를 만들어요. 한글·한자는 시스템 CJK 글꼴로 그려져요. */
    private fun render(name: String, lines: List<String>): Uri {
        val bitmap = Bitmap.createBitmap(1400, 850, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 44f
            typeface = Typeface.DEFAULT
        }
        lines.forEachIndexed { index, text -> canvas.drawText(text, 80f, 150f + index * 120f, paint) }
        val file = File(context.cacheDir, name)
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        files += file
        return Uri.fromFile(file)
    }

    /** 같은 비트맵으로 1단계(한국어)와 2단계(중국어 후보)를 함께 읽어요. */
    private suspend fun readBoth(uri: Uri): Pair<OcrResult, AlternativePass> {
        val pass = engine.staged.readKorean(uri.toString())
        try {
            return pass.result to pass.readAlternatives()
        } finally {
            pass.close()
        }
    }

    /** 2단계 결과에서 한국어 줄만(새 줄 빼고, 후보 지우고) */
    private fun koreanLinesOf(result: OcrResult): List<OcrLine> =
        result.lines.filter { it.text.isNotEmpty() }.map { it.copy(alternatives = emptyList(), alternativeConfidences = emptyList()) }

    private fun hasHanjaRun(text: String): Boolean =
        text.windowed(2).any { pair -> pair.all { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN } }

    private fun describe(result: OcrResult): String = result.lines.joinToString("\n") { line ->
        "[${line.text}] 후보 ${line.alternatives}"
    }

    @Test
    fun normalCardKoreanTextIsUnchangedByAlternatives() = runBlocking {
        val uri = render(
            "hanja-alt-normal.png",
            listOf("김가상", "(주)가상누리 플랫폼개발팀 과장", "서울특별시 강남구 테헤란로 427", "M. 010-0000-1234", "sample@example.com"),
        )

        val single = engine.recognize(uri)
        val (first, second) = readBoth(uri)
        Log.i(TAG, "정상 명함 1단계:\n${first.text}\n2단계:\n${describe(second.result)}\n집계: ${second.stats.summary()}")

        // 1단계는 OcrEngine 계약의 한 번 인식(1.0.0과 같은 결과)과 같아요.
        assertEquals(single.text, first.text)
        assertEquals(single.lines, first.lines)
        // 2단계를 돌려도 한국어 줄 글자·좌표·순서·원문은 그대로예요.
        assertEquals(first.text, second.result.text)
        assertEquals(first.lines, koreanLinesOf(second.result))
    }

    @Test
    fun hanjaAddressCardGetsHanjaAlternativesWithoutChangingKoreanText() = runBlocking {
        val uri = render(
            "hanja-alt-address.png",
            listOf("김가상", "서울特別市 江南區 論峴洞 45", "M. 010-0000-1234"),
        )

        val (first, second) = readBoth(uri)
        Log.i(TAG, "한자 주소 1단계:\n${first.text}\n2단계:\n${describe(second.result)}\n집계: ${second.stats.summary()}")

        // 한국어 글자는 한 글자도 바뀌지 않아요(D1: 서울→서量 같은 교체가 text에 생기면 안 돼요).
        assertEquals(first.text, second.result.text)
        assertEquals(first.lines, koreanLinesOf(second.result))
        // 후보에 중국어 인식기가 읽은 한자가 들어와요(D5: "한자가 어딘가 있다"보다 구체적으로 기대 묶음을 봐요).
        val alternatives = second.result.lines.flatMap { it.alternatives }
        assertTrue("두 글자 이상 이어진 한자 후보가 있어야 해요:\n${describe(second.result)}", alternatives.any(::hasHanjaRun))
        assertTrue(
            "特別市나 江南區가 든 후보가 있어야 해요:\n${describe(second.result)}",
            alternatives.any { "特別市" in it || "江南區" in it },
        )
        assertTrue(second.stats.linesWithAlternatives + second.stats.addedLines > 0)
        // 실제 인식기는 글자마다 신뢰도를 줘요. 파서가 도로 이름을 거를 때 써요.
        val hanjaLine = second.result.lines.first { it.alternatives.any(::hasHanjaRun) }
        assertEquals(hanjaLine.alternatives.size, hanjaLine.alternativeConfidences.size)
        assertTrue(hanjaLine.alternativeConfidences.first().any { it != null })
    }

    @Test
    fun twoStageReaderUsesAlternativesOnDevice() = runBlocking {
        val uri = render(
            "hanja-alt-reader.png",
            listOf("김가상", "서울特別市 江南區 論峴洞 45", "M. 010-0000-1234"),
        )
        val seen = mutableListOf<OcrResult>()
        val parser = object : CardParser {
            override fun parse(result: OcrResult): ParsedCardFields {
                seen += result
                return ParsedCardFields()
            }

            override fun wantsAlternativeReadings(result: OcrResult, parsed: ParsedCardFields) = true
        }
        val reader = TwoStageReader(parser, alternativesEnabled = true, info = { Log.i(TAG, it) }, warn = { m, e -> Log.w(TAG, m, e) })

        val pass = engine.staged.readKorean(uri.toString())
        val reading = try {
            reader.read(pass)
        } finally {
            pass.close()
        }

        assertEquals(TwoStageReader.Stage.ALTERNATIVES, reading.stage)
        assertEquals(2, seen.size)
        assertEquals(seen.first().text, reading.rawText)
        assertTrue(reading.ocr.lines.any { it.alternatives.isNotEmpty() })
    }

    private companion object {
        const val TAG = "BizCardScanTest"
    }
}
