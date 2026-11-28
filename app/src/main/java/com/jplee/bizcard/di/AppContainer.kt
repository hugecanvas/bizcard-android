package com.jplee.bizcard.di

import android.content.Context
import com.jplee.bizcard.data.DataModule
import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.CardScanner
import com.jplee.bizcard.domain.FolderManager
import com.jplee.bizcard.domain.OcrEngine
import com.jplee.bizcard.domain.SettingsRepository
import com.jplee.bizcard.parser.ParserModule
import com.jplee.bizcard.scan.ScanModule

/**
 * 수동 DI 컨테이너. 각 모듈은 자기 XxxModule.kt 의 provide 함수만 바꿔서 구현체를 연결해요.
 * 이 파일은 Coordinator 소유예요.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val settingsRepository: SettingsRepository = DataModule.provideSettingsRepository(appContext)
    val cardRepository: CardRepository = DataModule.provideCardRepository(appContext)
    val cardParser: CardParser = ParserModule.provideCardParser()
    val ocrEngine: OcrEngine = ScanModule.provideOcrEngine(appContext)
    val folderManager: FolderManager = ScanModule.provideFolderManager(appContext, settingsRepository)
    val cardScanner: CardScanner = ScanModule.provideCardScanner(
        context = appContext,
        cardRepository = cardRepository,
        settingsRepository = settingsRepository,
        ocrEngine = ocrEngine,
        cardParser = cardParser,
        folderManager = folderManager,
    )
}
