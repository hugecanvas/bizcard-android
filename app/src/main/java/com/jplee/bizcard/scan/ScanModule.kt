package com.jplee.bizcard.scan

import android.content.Context
import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.CardScanner
import com.jplee.bizcard.domain.FolderManager
import com.jplee.bizcard.domain.OcrEngine
import com.jplee.bizcard.domain.SettingsRepository

/**
 * scan 모듈 구현체 연결 (담당: dev-scan)
 * - OCR: ML Kit 한국어 온디바이스 인식. 파서가 원할 때만 같은 비트맵을 중국어 인식기로 다시 읽어 줄마다 후보를 붙여요
 *   ([MlKitOcrEngine], [TwoStageReader], [AlternativeReadings]). 스위치는 [ScanConfig.HANJA_ALTERNATIVES_ENABLED]
 * - 기존 명함 정리: 파서 규칙 버전이 오르면 첫 스캔 전에 한 번 ([ExistingCardRefresher])
 * - 폴더: SAF 영구 권한 ([SafFolderManager])
 * - 스캔: 폴더 나열 → OCR → 파서 → 저장 ([DefaultCardScanner]) + WorkManager 주기 스캔 ([ScanWorker])
 *   + 앱이 떠 있는 동안 MediaStore 변경 감지 ([NewImageWatcher])
 */
object ScanModule {
    fun provideOcrEngine(context: Context): OcrEngine = MlKitOcrEngine(context)

    fun provideFolderManager(context: Context, settingsRepository: SettingsRepository): FolderManager =
        SafFolderManager(context, settingsRepository)

    fun provideCardScanner(
        context: Context,
        cardRepository: CardRepository,
        settingsRepository: SettingsRepository,
        ocrEngine: OcrEngine,
        cardParser: CardParser,
        folderManager: FolderManager,
    ): CardScanner {
        val scanner = DefaultCardScanner(
            context = context,
            settingsRepository = settingsRepository,
            folderManager = folderManager,
            cardRepository = cardRepository,
            cardParser = cardParser,
            ocrEngine = ocrEngine,
        )
        NewImageWatcher(context) { scanner.requestScan() }.attach()
        return scanner
    }
}
