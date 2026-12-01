package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.CardRepository
import com.jplee.bizcard.domain.SettingsRepository
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.ParsedCardFields
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/**
 * 파서 규칙이 바뀌었을 때 이미 저장된 명함을 한 번 정리해요(v1.1, 계획서 4절 "기존 명함 정리").
 * Android 의존이 없어 가짜 파서·저장소로 단위 테스트해요.
 *
 * - [runOnce]는 프로세스(앱 범위)에서 한 번만 일을 해요. [DefaultCardScanner]가 스캔 직렬화
 *   ([CoalescingScanRunner]) 안에서 매 스캔 전에 부르므로, 첫 스캔 전에 끝나고 스캔과 동시에 돌지 않아요.
 *   다시 인식도 시작 전에 불러서 정리와 겹치지 않게 해요(자체 [Mutex]).
 * - `parser.version`이 [BASELINE_PARSER_VERSION](1.0.0 규칙) 이하이면 아무것도 하지 않아요(설정도 그대로).
 *   1.0.0 명함은 모두 그 규칙으로 만들어졌으니 정리할 것이 없어요.
 * - 저장된 버전(`AppSettings.parserVersion`)이 `parser.version`보다 작으면 모든 명함에
 *   `parser.refine(기존 값, rawText)`를 적용하고, 값이 바뀐 명함만 `updateOcrFields`로 저장해요.
 *   rawText·imagePath·updatedAt은 그대로 넘기고, 메모·즐겨찾기는 그 함수가 건드리지 않아요.
 * - 끝나면 `setParserVersion(parser.version)`을 저장해요. 중간에 앱이 꺼지면 버전이 저장되지 않아
 *   다음 실행에서 처음부터 다시 해요(refine은 멱등이라 이미 정리한 명함은 바뀌지 않아요).
 * - 명함 하나의 실패는 로그만 남기고 다음 명함으로 넘어가요.
 *   - refine이 던지면(같은 입력이면 다시 해도 같으므로) 그 명함은 건너뛰고 버전은 저장해요.
 *   - 읽기·저장이 실패하면(일시적일 수 있음) 나머지는 계속하되 버전은 저장하지 않아 다음 실행에서 다시 해요.
 *
 * 저장 전 보호(파서 계약을 scan에서 한 번 더 지켜요):
 * - 값이 있던 연락처(휴대폰·유선·팩스·이메일·웹사이트)는 바꾸지 않아요. 비어 있던 연락처만 채워요.
 * - 값이 있던 필드를 빈 값으로 지우지 않아요(정리는 "형태만" 바꿔요).
 * - 새로 채운 값은 스캔과 같은 저장 형식으로 다듬어요(앞뒤 공백, 전화번호 형식).
 */
internal class ExistingCardRefresher(
    private val cardRepository: CardRepository,
    private val settings: SettingsRepository,
    private val parser: CardParser,
    private val log: (message: String, error: Throwable?) -> Unit = { _, _ -> },
) {

    /** 한 번의 정리 결과(로그·테스트용). */
    data class Result(
        /** 정리할 필요가 있었는지(파서 버전이 저장된 버전보다 컸는지) */
        val needed: Boolean,
        val total: Int = 0,
        val changed: Int = 0,
        /** refine이 실패해 건너뛴 명함 수 */
        val refineFailed: Int = 0,
        /** 읽기·저장이 실패한 명함 수 */
        val storageFailed: Int = 0,
        /** 버전까지 저장했는지 */
        val versionSaved: Boolean = false,
    )

    private val mutex = Mutex()
    private var attempted = false

    /** 프로세스에서 처음 불렸을 때만 [refresh]를 해요. 실패해도 이번 실행에서는 다시 하지 않아요(스캔을 늦추지 않게). */
    suspend fun runOnce() {
        mutex.withLock {
            if (attempted) return
            try {
                refresh()
            } catch (e: CancellationException) {
                // 취소면(프로세스 종료 등) 다음 호출에서 다시 해요.
                throw e
            } catch (e: Throwable) {
                log("기존 명함 정리 실패, 다음 실행에서 다시 해요", e)
            }
            attempted = true
        }
    }

    /** 필요하면 기존 명함을 정리해요. 취소 말고는 던지지 않아요(설정·목록 읽기 실패는 로그 후 needed=true, 저장 안 함). */
    suspend fun refresh(): Result {
        val target = try {
            parser.version
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("파서 규칙 버전 확인 실패", e)
            return Result(needed = false)
        }
        if (target <= BASELINE_PARSER_VERSION) return Result(needed = false)

        val saved = try {
            settings.current().parserVersion
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("저장된 파서 규칙 버전 읽기 실패", e)
            return Result(needed = true)
        }
        if (saved >= target) return Result(needed = false)

        val ids = try {
            cardRepository.observeCards().first().map { it.id }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("기존 명함 목록 읽기 실패", e)
            return Result(needed = true)
        }

        var changed = 0
        var refineFailed = 0
        var storageFailed = 0
        for (id in ids) {
            currentCoroutineContext().ensureActive()
            when (refreshCard(id)) {
                CardOutcome.CHANGED -> changed++
                CardOutcome.UNCHANGED -> Unit
                CardOutcome.REFINE_FAILED -> refineFailed++
                CardOutcome.STORAGE_FAILED -> storageFailed++
            }
        }

        var versionSaved = false
        if (storageFailed == 0) {
            try {
                settings.setParserVersion(target)
                versionSaved = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                log("파서 규칙 버전 저장 실패, 다음 실행에서 다시 정리해요", e)
            }
        } else {
            log("기존 명함 정리 중 저장 실패 ${storageFailed}건, 다음 실행에서 다시 정리해요", null)
        }
        log(
            "기존 명함 정리: 규칙 v$saved→v$target, 전체 ${ids.size}, 바뀜 $changed, " +
                "정리 실패 $refineFailed, 저장 실패 $storageFailed",
            null,
        )
        return Result(
            needed = true,
            total = ids.size,
            changed = changed,
            refineFailed = refineFailed,
            storageFailed = storageFailed,
            versionSaved = versionSaved,
        )
    }

    private enum class CardOutcome { CHANGED, UNCHANGED, REFINE_FAILED, STORAGE_FAILED }

    private suspend fun refreshCard(id: Long): CardOutcome {
        // 목록을 읽은 뒤 바뀌었을 수 있어 저장 직전에 다시 읽어요.
        val card = try {
            cardRepository.getCard(id) ?: return CardOutcome.UNCHANGED // 그 사이 지워짐
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("기존 명함 읽기 실패: id=$id", e)
            return CardOutcome.STORAGE_FAILED
        }
        val existing = fieldsOf(card)
        val refined = try {
            guarded(existing, parser.refine(existing, card.rawText))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("기존 명함 정리 규칙 실패(건너뛰어요): id=$id", e)
            return CardOutcome.REFINE_FAILED
        }
        if (refined == existing) return CardOutcome.UNCHANGED
        return try {
            cardRepository.updateOcrFields(
                id = card.id,
                fields = refined,
                rawText = card.rawText,
                imagePath = card.imagePath,
                // 사용자가 고친 것이 아니라 규칙 정리라서 수정 시각은 그대로 둬요.
                updatedAt = card.updatedAt,
            )
            CardOutcome.CHANGED
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("기존 명함 정리 저장 실패: id=$id", e)
            CardOutcome.STORAGE_FAILED
        }
    }

    companion object {
        /** 1.0.0 파서 규칙 버전(CardParser.version 기본값). 이 버전 이하이면 정리할 것이 없어요. */
        const val BASELINE_PARSER_VERSION = 1

        fun fieldsOf(card: BusinessCard) = ParsedCardFields(
            name = card.name,
            nameEn = card.nameEn,
            company = card.company,
            department = card.department,
            jobTitle = card.jobTitle,
            mobile = card.mobile,
            phone = card.phone,
            fax = card.fax,
            email = card.email,
            website = card.website,
            address = card.address,
        )

        /**
         * refine 결과에 저장 전 보호를 적용해요.
         * - 연락처: 기존 값이 있으면 기존 값, 비어 있었으면 refine 값(스캔과 같은 형식으로 다듬음)
         * - 그 밖: refine 값(앞뒤 공백 제거). 다만 기존 값이 있었는데 빈 값이 되면 기존 값을 둬요.
         * - refine이 바꾸지 않은 필드는 손대지 않아요(기존 값 그대로, 형식 다듬기도 하지 않음).
         */
        fun guarded(existing: ParsedCardFields, refined: ParsedCardFields): ParsedCardFields {
            val normalized = ScanRules.normalized(refined)
            fun text(old: String, new: String, newNormalized: String): String = when {
                new == old -> old
                newNormalized.isBlank() -> old
                else -> newNormalized
            }
            fun contact(old: String, new: String, newNormalized: String): String =
                if (old.isNotBlank()) old else text(old, new, newNormalized)
            return ParsedCardFields(
                name = text(existing.name, refined.name, normalized.name),
                nameEn = existing.nameEn,
                company = text(existing.company, refined.company, normalized.company),
                department = text(existing.department, refined.department, normalized.department),
                jobTitle = text(existing.jobTitle, refined.jobTitle, normalized.jobTitle),
                mobile = contact(existing.mobile, refined.mobile, normalized.mobile),
                phone = contact(existing.phone, refined.phone, normalized.phone),
                fax = contact(existing.fax, refined.fax, normalized.fax),
                email = contact(existing.email, refined.email, normalized.email),
                website = contact(existing.website, refined.website, normalized.website),
                address = text(existing.address, refined.address, normalized.address),
            )
        }
    }
}
