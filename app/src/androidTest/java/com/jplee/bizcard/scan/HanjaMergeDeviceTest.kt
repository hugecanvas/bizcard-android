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
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * 실제 ML Kit 한국어·중국어 인식기로 합치기를 확인하는 기기 테스트(v1.1). 가상 데이터만 써요.
 * 실행: gradle-locked.ps1 connectedDebugAndroidTest (에뮬레이터/기기 필요, Checker 담당).
 *
 * - normalCard…: 한자가 없는 명함은 합치기 전후 결과가 글자·좌표까지 같아야 해요(가장 중요한 약속).
 * - hanjaAddress…: 한자 주소 줄에 중국어 인식기가 읽은 한자가 들어와야 해요. 실패하면 logcat의
 *   "BizCardScan" 줄(제외 사유별 집계)을 보고 [HanjaMerge]의 기준값을 조정해요.
 */
@RunWith(AndroidJUnit4::class)
class HanjaMergeDeviceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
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

    private fun hasHanjaRun(text: String): Boolean =
        text.windowed(2).any { pair -> pair.all { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN } }

    @Test
    fun normalCardIsIdenticalWithAndWithoutHanjaMerge() = runBlocking {
        val uri = render(
            "hanja-merge-normal.png",
            listOf("김가상", "(주)가상누리 플랫폼개발팀 과장", "서울특별시 강남구 테헤란로 427", "M. 010-0000-1234", "sample@example.com"),
        )

        val koreanOnly = MlKitOcrEngine(context, mergeHanja = false).recognize(uri)
        val merged = MlKitOcrEngine(context).recognize(uri)
        Log.i(TAG, "정상 명함 한국어만:\n${koreanOnly.text}\n합친 결과:\n${merged.text}")

        assertEquals(koreanOnly.text, merged.text)
        assertEquals(koreanOnly.lines, merged.lines)
    }

    @Test
    fun hanjaAddressGetsHanjaFromChineseRecognizer() = runBlocking {
        val uri = render(
            "hanja-merge-address.png",
            listOf("김가상", "서울特別市 江南區 論峴洞 45", "M. 010-0000-1234"),
        )

        val koreanOnly = MlKitOcrEngine(context, mergeHanja = false).recognize(uri)
        val merged = MlKitOcrEngine(context).recognize(uri)
        Log.i(TAG, "한자 주소 한국어만:\n${koreanOnly.text}\n합친 결과:\n${merged.text}")

        assertTrue("합친 결과에 두 글자 이상 이어진 한자가 있어야 해요: ${merged.text}", hasHanjaRun(merged.text))
        // 한자가 없는 줄(이름·전화)은 합치기 전과 같아요.
        val untouched = koreanOnly.lines.filter { line -> "010" in line.text || line.text == "김가상" }
        assertTrue("이름·전화 줄을 찾지 못했어요: ${koreanOnly.text}", untouched.isNotEmpty())
        untouched.forEach { line -> assertTrue("바뀌면 안 되는 줄: ${line.text}", line in merged.lines) }
    }

    private companion object {
        const val TAG = "BizCardScanTest"
    }
}
