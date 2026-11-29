package com.jplee.bizcard.data.db

import com.jplee.bizcard.domain.model.ImportStatus
import com.jplee.bizcard.scan.DocumentKeys

/** v1 imports 테이블의 한 행 (마이그레이션용) */
internal data class LegacyImportRow(
    val sourceUri: String,
    val lastModified: Long,
    val size: Long,
    val cardId: Long?,
    val status: String,
    val importedAt: Long,
    val displayName: String = "",
)

/** 정규화한 키로 다시 쓸 imports 그룹: 예전 키들을 지우고 [keep] 한 행만 넣어요. */
internal data class ImportRewrite(val removeKeys: List<String>, val keep: LegacyImportRow)

/**
 * DB v1 → v2 중복 방지 키 정규화의 순수 로직 (JVM 단위 테스트 대상).
 * v1은 sourceUri에 선택한 폴더(tree)가 들어간 URI를 저장했어요. v2는 tree와 무관한 키([DocumentKeys])를 써요.
 */
internal object LegacyKeyMigration {

    /** 예전 sourceUri → 정규화 키. 해석할 수 없는 값은 그대로 둬요. */
    fun normalizedKey(old: String): String = DocumentKeys.normalize(old) ?: old

    /**
     * imports 행들을 정규화 키로 묶고, 키가 겹치면 한 행만 남겨요.
     * 남기는 순서: cardId가 있는 행 → 상태(IMPORTED > NOT_A_CARD > FAILED > 알 수 없음) → 최근 처리.
     * (IMPORTED이면서 cardId가 없는 행은 사용자가 지운 명함이라, 실패 기록보다 먼저 남겨 되살아나지 않게 해요.)
     * 파일 이름이 비어 있으면 문서 id의 마지막 경로 조각으로 채워요.
     * 키가 그대로이고 채울 이름도 없는 행은 결과에 넣지 않아요.
     */
    fun planImports(rows: List<LegacyImportRow>): List<ImportRewrite> =
        rows.groupBy { normalizedKey(it.sourceUri) }.mapNotNull { (key, group) ->
            val winner = group.minWith(keepOrder)
            val name = winner.displayName.ifBlank { DocumentKeys.fileNameOf(key) }
            val keep = winner.copy(sourceUri = key, displayName = name)
            val unchanged = group.size == 1 && winner.sourceUri == key && winner.displayName == name
            if (unchanged) null else ImportRewrite(removeKeys = group.map { it.sourceUri }, keep = keep)
        }

    private val keepOrder: Comparator<LegacyImportRow> = compareBy<LegacyImportRow>(
        { if (it.cardId != null) 0 else 1 },
        { statusRank(it.status) },
        { -it.importedAt },
    )

    private fun statusRank(status: String): Int = when (status) {
        ImportStatus.IMPORTED.name -> 0
        ImportStatus.NOT_A_CARD.name -> 1
        ImportStatus.FAILED.name -> 2
        else -> 3
    }
}
