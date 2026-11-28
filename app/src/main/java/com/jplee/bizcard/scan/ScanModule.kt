package com.jplee.bizcard.scan

import android.content.Context
import android.net.Uri
import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.CardScanner
import com.jplee.bizcard.domain.FolderManager
import com.jplee.bizcard.domain.OcrEngine
import com.jplee.bizcard.domain.SettingsRepository
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ScanState
import com.jplee.bizcard.domain.model.ScanSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * [임시 구현 - scan 담당이 ML Kit OCR / SAF 폴더 / 스캔 파이프라인 / WorkManager로 교체해요]
 */
object ScanModule {
    fun provideOcrEngine(context: Context): OcrEngine = PlaceholderOcrEngine()

    fun provideFolderManager(context: Context, settingsRepository: SettingsRepository): FolderManager =
        PlaceholderFolderManager(settingsRepository)

    fun provideCardScanner(
        context: Context,
        cardRepository: CardRepository,
        settingsRepository: SettingsRepository,
        ocrEngine: OcrEngine,
        cardParser: CardParser,
        folderManager: FolderManager,
    ): CardScanner = PlaceholderCardScanner()
}

private class PlaceholderOcrEngine : OcrEngine {
    override suspend fun recognize(imageUri: Uri): OcrResult = OcrResult(text = "", lines = emptyList())
}

private class PlaceholderFolderManager(private val settings: SettingsRepository) : FolderManager {
    override suspend fun setFolder(treeUri: Uri) = settings.setFolderUri(treeUri.toString())
    override fun hasAccess(treeUri: String?): Boolean = treeUri != null
    override fun displayName(treeUri: String?): String? = treeUri?.let { Uri.parse(it).lastPathSegment }
}

private class PlaceholderCardScanner : CardScanner {
    override val state: StateFlow<ScanState> = MutableStateFlow(ScanState.Idle)
    override suspend fun scanNow(force: Boolean): ScanSummary = ScanSummary()
    override fun requestScan(force: Boolean) = Unit
    override suspend fun reprocess(cardId: Long): Boolean = false
    override fun schedulePeriodicScan() = Unit
}
