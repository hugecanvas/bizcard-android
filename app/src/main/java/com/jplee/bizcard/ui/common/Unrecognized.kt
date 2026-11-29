package com.jplee.bizcard.ui.common

import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.CardScanner
import com.jplee.bizcard.domain.model.ImportRecord
import com.jplee.bizcard.domain.model.ScanState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** "인식하지 못한 사진"(명함 아님, 처리 실패) 목록과 "전체 다시 스캔" 확인 흐름. 목록·설정 화면이 함께 써요. */
object UnrecognizedImports {

    /**
     * 명함으로 등록되지 않은 사진 목록. 스캔이 새로 끝날 때마다 다시 구독해서,
     * 저장소가 한 번만 내보내는 구현이어도 최신 목록을 보여줘요. 읽기에 실패하면 빈 목록이에요.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(cardScanner: CardScanner, cardRepository: CardRepository): Flow<List<ImportRecord>> =
        cardScanner.state
            .map { (it as? ScanState.Finished)?.finishedAt ?: 0L }
            .distinctUntilChanged()
            .flatMapLatest {
                // 한 번 실패해도 다음 스캔 완료 때 다시 구독하도록 안쪽에서 잡아요.
                cardRepository.observeUnrecognizedImports().catch { emit(emptyList()) }
            }
}

/**
 * "전체 다시 스캔" 확인 다이얼로그 상태. 누르면 다시 처리될 수 있는 기록 수를 세어 보여주고,
 * 확인해야 강제 스캔을 요청해요. ViewModel 범위([scope])에 두어 회전해도 유지돼요.
 */
class RescanPrompt(
    private val scope: CoroutineScope,
    private val cardRepository: CardRepository,
    private val cardScanner: CardScanner,
) {
    private val _preview = MutableStateFlow<RescanPreview?>(null)

    /** null이면 닫힘 */
    val preview: StateFlow<RescanPreview?> = _preview.asStateFlow()

    private var loading = false

    fun request() {
        if (_preview.value != null || loading) return
        loading = true
        scope.launch {
            try {
                val records = runCatchingNonCancellation { cardRepository.allImports() }.getOrDefault(emptyList())
                _preview.value = RescanPreview.from(records)
            } finally {
                loading = false
            }
        }
    }

    /** @return 스캔을 요청했으면 true (다이얼로그가 열려 있을 때만) */
    fun confirm(): Boolean {
        if (_preview.value == null) return false
        _preview.value = null
        cardScanner.requestScan(force = true)
        return true
    }

    fun dismiss() {
        _preview.value = null
    }

    companion object {
        const val STARTED_MESSAGE = "전체 다시 스캔을 시작했어요"
    }
}
