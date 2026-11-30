package com.jplee.bizcard.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 합친 읽기(중국어 뼈대 + 또렷한 한글) 규칙. 결과는 후보일 뿐이고 한국어 줄 글자는 바뀌지 않아요.
 * "실측" 테스트는 에뮬레이터에서 녹화한 인식기 글자·위치·신뢰도(2026-11-30, 가상 명함)를 그대로 옮긴 거예요.
 */
class GlyphFusionTest {

    /** "서[92-137 0.85] 울[137-177 0.94] | 호[325-406 0.08]" 꼴(| 는 띄어쓰기)로 줄을 만들어요. */
    private fun line(spec: String, top: Int = 100, bottom: Int = 130): OcrTextLine {
        val words = spec.split(" | ").map { word ->
            OcrWord(
                Regex("""(\S)\[(\d+)-(\d+) ([0-9.]+)]""").findAll(word).map { m ->
                    val (text, left, right, confidence) = m.destructured
                    OcrGlyph(text, OcrBox(left.toInt(), top, right.toInt(), bottom), confidence.toFloat())
                }.toList(),
            )
        }
        return OcrTextLine(words.joinToString(" ") { it.text }, OcrBox.unionOf(words.mapNotNull { it.box }), words)
    }

    private fun fuse(korean: String, chinese: String): OcrReading? = GlyphFusion.fuse(line(korean), line(chinese).words)

    /** 글자 폭 40px, 낱말 사이 20px로 이어 놓은 줄(신뢰도가 같은 낱말들) */
    private fun plain(vararg words: Pair<String, Float?>): OcrTextLine {
        var x = 100
        val made = words.map { (text, confidence) ->
            val word = OcrWord(OcrLineBuilder.evenSplit(text, OcrBox(x, 100, x + 40 * text.length, 140), confidence))
            x += 40 * text.length + 20
            word
        }
        return OcrTextLine(made.joinToString(" ") { it.text }, OcrBox.unionOf(made.mapNotNull { it.box }), made)
    }

    // ── 실측 ──

    @Test
    fun `실측 h10 - 한글 도로 이름 테헤란은 한국어에서, 앞뒤 한자는 중국어에서 가져와요`() {
        val reading = fuse(
            "서[81-135 0.83]울[135-195 0.94]금[195-253 0.16] | H[252-299 0.34]짧[299-339 0.05] | " +
                "테[355-398 0.75]헤[398-425 0.41]란[425-469 0.91] | 1[485-492 0.85]5[501-513 0.91]2[516-530 0.79],[532-536 0.69] | " +
                "1[551-559 0.84]0[566-580 0.77]점[583-609 0.02]",
            "对[81-132 0.48]鲁[132-163 0.07]特[163-193 0.56]別[193-223 0.50]市[223-245 0.79] | " +
                "江[264-291 0.71]南[291-321 0.92]區[321-357 0.50]印[357-392 0.09]创[392-422 0.09]赴[422-452 0.07]路[452-474 0.80] | " +
                "1[485-492 0.89]5[501-513 0.95]2[516-530 0.73],[532-536 0.51] | 1[551-559 0.83]0[566-580 0.58]層[583-609 0.09]",
        )!!

        assertEquals("서울特別市 江南區테헤란路 152, 10層", reading.text)
        assertEquals(reading.text.length, reading.confidences.size)
        assertEquals("띄어쓰기는 신뢰도가 없어요", null, reading.confidences[reading.text.indexOf(' ')])
        assertEquals("한글은 한국어 신뢰도", 0.75f, reading.confidences[reading.text.indexOf('테')])
        assertEquals("한자는 중국어 신뢰도", 0.80f, reading.confidences[reading.text.indexOf('路')])
    }

    @Test
    fun `실측 p13 - 빠뜨린 한자까지 늘어난 한국어 상자가 진짜 한자를 지우지 않아요`() {
        // 울의 상자(136~208)가 特·別을 덮지만, 두 글자 짝은 신뢰도 합이 가장 낮은 对量이에요.
        val reading = fuse(
            "서[82-136 0.85]울[136-208 0.93] | 강[253-279 0.91]남[285-309 0.87]구[312-339 0.86] | " +
                "습[353-380 0.05]4[383-410 0.04]로[413-421 0.06]7[422-438 0.09] | 4[452-468 0.83]5[471-483 0.72],[486-489 0.81] | " +
                "가[505-548 0.92]상[548-576 0.81]빌[576-603 0.69]딩[603-617 0.88] | 3[634-647 0.88]층[650-677 0.79]",
            "对[82-131 0.33]量[131-161 0.07]特[161-194 0.65]別[194-224 0.63]市[224-246 0.77] | " +
                "召[265-307 0.18]子[307-356 0.07]論[356-392 0.79]幌[392-425 0.16]洞[425-447 0.62] | " +
                "4[458-471 0.93]5[471-485 0.64],[485-510 0.29]升[510-543 0.06]さ[543-573 0.10]里[573-603 0.09]日[603-631 0.04]" +
                "3[631-658 0.86]春[658-686 0.09]",
        )!!

        assertEquals("서울特別市 강남구論幌洞 45, 가상빌딩 3층", reading.text)
        assertEquals("오인식 한자는 낮은 신뢰도 그대로(파서가 공식 동 이름으로 바로잡아요)", 0.16f, reading.confidences[reading.text.indexOf('幌')])
    }

    @Test
    fun `실측 h17 - 한 글자 街와 숫자를 잃지 않아요`() {
        val reading = fuse(
            "서[92-116 0.82]울[122-148 0.96] | 후[165-187 0.14]료[192-219 0.23] | " +
                "초[257-277 0.21]꾸[277-303 0.30]롭[303-326 0.02]1[326-339 0.72] | 6[380-394 0.68]1[398-405 0.87]-[413-422 0.66]1[427-434 0.83]",
            "对[83-131 0.18]鲁[131-167 0.13]中[167-198 0.77]區[198-234 0.85]太[234-272 0.51]平[272-300 0.60]路[300-323 0.91]" +
                "1[323-347 0.27]街[347-370 0.20] | 6[385-400 0.91]1[400-413 0.86]-[413-426 0.85]1[426-447 0.72]",
        )!!

        assertEquals("서울中區太平路1街 61-1", reading.text)
        assertEquals("숫자는 더 자신 있게 읽은 쪽", 0.72f, reading.confidences[reading.text.indexOf('1')])
    }

    @Test
    fun `실측 h20 - 믿을 한글이 없으면 합친 읽기가 없어요`() {
        // 한 글자 과(0.56)는 쓰레기예요. 한 글자는 0.7 이상일 때만 믿어요.
        assertNull(
            fuse(
                "t[92-127 0.04]써[127-152 0.04]표[152-191 0.02]과[191-218 0.56] | 과[292-314 0.14]과[317-340 0.04] | 7[430-442 0.60]",
                "光[92-127 0.84]州[127-152 0.97]廣[152-177 0.39]城[177-203 0.33]市[203-233 0.84]西[233-263 0.57]區[263-291 0.88]" +
                    "背[291-321 0.06]武[321-349 0.82]中[349-377 0.65]央[377-402 0.48]路[402-425 0.77]7[425-442 0.73]",
            ),
        )
    }

    // ── 규칙 ──

    @Test
    fun `또렷한 한글 줄은 중국어가 자신 있게 읽은 글자가 있어도 합친 읽기가 없어요`() {
        // 실측: 부 → 早 0.79, 김 → 召 0.82처럼 한글을 자신 있게 잘못 읽는 글자가 6.6% 있어요. 글자 수로 짝지어 모두 바꿔요.
        assertNull(GlyphFusion.fuse(plain("김가람" to 0.82f, "부장" to 0.8f), plain("召升哥" to 0.6f, "早长" to 0.7f).words))
        assertNull(GlyphFusion.fuse(plain("서울특별시" to 0.95f, "강남구" to 0.93f), plain("什兮特別市" to 0.9f, "江南口" to 0.85f).words))
    }

    @Test
    fun `한글보다 자신 있게 읽은 한자는 바꾸지 않아요`() {
        val reading = GlyphFusion.fuse(plain("서울" to 0.95f, "강남" to 0.55f), plain("对量" to 0.1f, "江南" to 0.9f).words)!!

        assertEquals("서울 江南", reading.text)
    }

    @Test
    fun `한글 도로 이름 뒤의 행정 단위 한 글자는 자신 있게 읽었을 때만 남아요`() {
        val korean = line("테[100-140 0.8]헤[140-180 0.8]란[180-240 0.8] | 1[260-280 0.9]")
        fun chinese(road: String) = line("印[100-140 0.1]创[140-180 0.1]赴[180-212 0.1]路[214-240 $road] | 1[260-280 0.9]").words

        assertEquals("테헤란路 1", GlyphFusion.fuse(korean, chinese("0.80"))?.text)
        assertNull("한자가 路 한 글자뿐이고 자신 없으면 읽을 만하지 않아요", GlyphFusion.fuse(korean, chinese("0.30")))
    }

    @Test
    fun `중국어가 빠뜨린 한글 낱말은 자기 자리에 끼워요`() {
        val korean = line("서[100-140 0.9]울[140-180 0.9] | 강[400-440 0.9]남[440-480 0.9]")
        val chinese = line("特[200-240 0.8]別[240-280 0.8]市[280-320 0.8]").words

        assertEquals("서울特別市강남", GlyphFusion.fuse(korean, chinese)?.text)
    }

    @Test
    fun `글자 위치나 신뢰도를 모르면 합치지 않아요`() {
        val chinese = plain("特別市" to 0.9f, "江南區" to 0.9f).words
        assertNull(GlyphFusion.fuse(OcrTextLine("서울케과", OcrBox(100, 100, 260, 140), emptyList()), chinese))
        assertNull("한국어 신뢰도를 모르면 믿을 한글이 없어요", GlyphFusion.fuse(plain("서울" to null), chinese))
        assertNull(GlyphFusion.fuse(plain("서울" to 0.9f), emptyList()))
    }

    @Test
    fun `한자 판정 - 통합 한자, 확장, 호환 한자`() {
        assertTrue(HanjaText.isHanja("江南區"))
        assertTrue(HanjaText.isHanja("丹")) // 호환 한자
        assertTrue(HanjaText.isHanja(String(Character.toChars(0x20000)))) // 확장 B
        assertFalse(HanjaText.isHanja("江남"))
        assertFalse(HanjaText.isHanja("ひ"))
        assertFalse(HanjaText.isHanja(""))
    }

    @Test
    fun `의미 있는 한자 수 - 획이 단순한 한자와 한글·숫자는 세지 않아요`() {
        assertEquals(3, HanjaText.meaningfulCount("江南區"))
        assertEquals(1, HanjaText.meaningfulCount("一二洞 3가"))
        assertEquals(0, HanjaText.meaningfulCount("02一一0000"))
    }
}
