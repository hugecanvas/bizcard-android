package com.jplee.bizcard.scan

/**
 * scan 동작 스위치 모음(v1.1).
 */
internal object ScanConfig {

    /**
     * 한자 주소용 2단계 인식 스위치.
     * - true: 한국어로 읽고 파싱한 뒤, 파서가 원할 때만([com.jplee.bizcard.domain.CardParser.wantsAlternativeReadings])
     *   같은 비트맵을 중국어 인식기로 한 번 더 읽어 줄마다 후보([com.jplee.bizcard.domain.model.OcrLine.alternatives])를
     *   붙이고 다시 파싱해요([TwoStageReader]).
     * - false: 1.0.0과 같은 한 번 인식(한국어만)이에요. 중국어 인식기는 만들지도 않아요.
     * 실기기 결과가 기준에 못 미치면 이 값만 false로 바꿔 배포해요.
     */
    const val HANJA_ALTERNATIVES_ENABLED: Boolean = true
}
