package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import kotlin.coroutines.cancellation.CancellationException

/** 이미지 한 장을 두 단계로 읽는 OCR(scan 내부). Android 구현은 [MlKitOcrEngine.staged]예요. */
internal interface StagedOcr {
    /**
     * 이미지를 디코드해 한국어 인식기로 읽어요(1단계). 디코드·인식이 실패하면 던져요.
     * 돌려받은 [KoreanPass]는 다 쓴 뒤 반드시 [KoreanPass.close]해요(비트맵 해제).
     * @param imageUri content:// 또는 file:// URI 문자열
     */
    suspend fun readKorean(imageUri: String): KoreanPass
}

/** 한국어로 읽은 이미지 한 장. 2단계를 위해 같은 비트맵을 들고 있어요. */
internal interface KoreanPass {
    /** 1단계 결과(한국어만). 1.0.0의 한 번 인식과 같은 결과예요. */
    val result: OcrResult

    /** 한국어 인식 시간(ms) */
    val elapsedMs: Long

    /**
     * 같은 비트맵을 중국어 인식기로 읽어 줄마다 후보를 붙인 결과(2단계). 한국어 줄 글자·순서는 [result]와 같아요.
     * 실패하면(인식기를 만들지 못함 포함) 던져요. 취소는 [CancellationException]이에요.
     */
    suspend fun readAlternatives(): AlternativePass

    /** 비트맵을 놓아요. 여러 번 불러도 돼요. */
    fun close()
}

/**
 * @param result 후보([com.jplee.bizcard.domain.model.OcrLine.alternatives])와 새 줄(글자 "")이 든 결과
 * @param chineseMs 중국어 인식 시간(ms)
 */
internal class AlternativePass(val result: OcrResult, val chineseMs: Long, val stats: AlternativeReadings.Stats)

/** 한 번만 읽는 OCR(예: 다른 [com.jplee.bizcard.domain.OcrEngine] 구현)을 [StagedOcr]로 감싸요. 2단계는 늘 실패예요. */
internal class SinglePassOcr(private val recognize: suspend (imageUri: String) -> OcrResult) : StagedOcr {
    override suspend fun readKorean(imageUri: String): KoreanPass {
        val result = recognize(imageUri)
        return object : KoreanPass {
            override val result: OcrResult = result
            override val elapsedMs: Long = 0
            override suspend fun readAlternatives(): AlternativePass =
                throw UnsupportedOperationException("이 OCR은 다른 인식기 후보를 주지 않아요")
            override fun close() {}
        }
    }
}

/**
 * 명함 한 장을 읽은 결과.
 * @param ocr 마지막으로 파서에 넘긴 결과(2단계를 돌았으면 후보 포함). text는 늘 한국어 결과 글자예요.
 * @param fields 파서 결과(정규화 전)
 */
internal data class CardReading(val ocr: OcrResult, val fields: ParsedCardFields, val stage: TwoStageReader.Stage) {
    /** 저장할 OCR 원문: 한국어 결과 글자(후보는 저장하지 않아요) */
    val rawText: String get() = ocr.text
}

/**
 * 한자 주소용 2단계 처리(v1.1, 순수 Kotlin → JVM 단위 테스트 대상). 등록 스캔과 다시 인식이 함께 써요.
 * 1. 한국어 결과로 파싱해요.
 * 2. 스위치([alternativesEnabled])가 켜져 있고 파서가 원할 때만([CardParser.wantsAlternativeReadings]) 같은 비트맵을
 *    중국어로 읽어 줄마다 후보를 붙이고([KoreanPass.readAlternatives]) 한 번 더 파싱해요.
 * 3. 2단계의 어떤 실패(중국어 인식, 후보 붙이기, 다시 파싱, 판단)도 1단계 결과로 이어 가요(FAILED로 만들지 않아요).
 *    1단계 파싱 실패만 던져요(지금처럼 FAILED).
 * 장마다 한 줄 로그(숫자만, 글자 내용 없음)를 남겨요.
 */
internal class TwoStageReader(
    private val parser: CardParser,
    /** false면 1.0.0과 같은 한 번 인식이에요(파서에 묻지도 않아요). */
    val alternativesEnabled: Boolean = ScanConfig.HANJA_ALTERNATIVES_ENABLED,
    private val info: (message: String) -> Unit = {},
    private val warn: (message: String, error: Throwable?) -> Unit = { _, _ -> },
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {

    enum class Stage {
        /** 스위치가 꺼져 1단계만 */
        DISABLED,

        /** 파서가 후보를 원하지 않아 1단계만 */
        NOT_REQUESTED,

        /** 2단계 결과를 씀 */
        ALTERNATIVES,

        /** 2단계가 실패해 1단계 결과를 씀 */
        FALLBACK,
    }

    suspend fun read(pass: KoreanPass): CardReading {
        val first = pass.result
        val parsed = parser.parse(first)
        val prefix = "OCR: 한국어 ${pass.elapsedMs}ms, 줄 ${first.lines.size}개"
        if (!alternativesEnabled) {
            info("$prefix, 2단계 끔(스위치)")
            return CardReading(first, parsed, Stage.DISABLED)
        }
        if (!wantsAlternatives(first, parsed)) {
            info("$prefix, 2단계 안 함(파서 요청 없음)")
            return CardReading(first, parsed, Stage.NOT_REQUESTED)
        }

        val started = clockMs()
        val second = try {
            pass.readAlternatives()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            warn("$prefix, 2단계 중국어 인식 실패(${clockMs() - started}ms), 1단계 결과를 써요", e)
            return CardReading(first, parsed, Stage.FALLBACK)
        }
        // 저장할 원문은 늘 한국어 결과 글자예요(후보·새 줄은 text에 들어가지 않아요).
        val withAlternatives = second.result.copy(text = first.text)
        val reparsed = try {
            parser.parse(withAlternatives)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            warn("$prefix, 2단계 다시 파싱 실패(${clockMs() - started}ms), 1단계 결과를 써요", e)
            return CardReading(first, parsed, Stage.FALLBACK)
        }
        info("$prefix, 2단계 함: 중국어 ${second.chineseMs}ms, 2단계 전체 ${clockMs() - started}ms, ${second.stats.summary()}")
        return CardReading(withAlternatives, reparsed, Stage.ALTERNATIVES)
    }

    private fun wantsAlternatives(result: OcrResult, parsed: ParsedCardFields): Boolean = try {
        parser.wantsAlternativeReadings(result, parsed)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        warn("파서 후보 요청 판단 실패, 1단계 결과를 써요", e)
        false
    }
}
