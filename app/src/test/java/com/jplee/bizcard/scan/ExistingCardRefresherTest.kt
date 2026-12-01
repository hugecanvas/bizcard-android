package com.jplee.bizcard.scan

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.model.BusinessCard
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 기존 명함 정리(파서 규칙 버전). 가상 데이터만 써요(010-0000-xxxx, example.com). */
@OptIn(ExperimentalCoroutinesApi::class)
class ExistingCardRefresherTest {

    /** 정해 둔 버전과 정리 규칙을 쓰는 가짜 파서. refine 호출 기록을 남겨요. */
    private class FakeParser(
        override val version: Int,
        private val rule: (ParsedCardFields, String) -> ParsedCardFields = { fields, _ -> fields },
    ) : CardParser {
        val refineCalls = mutableListOf<String>()
        override fun parse(result: OcrResult): ParsedCardFields = ParsedCardFields()
        override fun refine(existing: ParsedCardFields, rawText: String): ParsedCardFields {
            refineCalls += rawText
            return rule(existing, rawText)
        }
    }

    /** 이름·회사의 한글 사이 공백을 빼고, 주소의 한자 두 개를 한글로 바꾸는 가짜 규칙(멱등) */
    private val spacingRule: (ParsedCardFields, String) -> ParsedCardFields = { fields, _ ->
        fields.copy(
            name = fields.name.replace(" ", ""),
            company = fields.company.replace("가상 누리", "가상누리"),
            address = fields.address.replace("江南區", "강남구"),
        )
    }

    private fun card(
        id: Long,
        name: String,
        company: String = "",
        address: String = "",
        mobile: String = "",
        email: String = "",
        rawText: String = "원문 $id",
    ) = BusinessCard(
        id = id,
        name = name,
        company = company,
        address = address,
        mobile = mobile,
        email = email,
        memo = "메모 $id",
        favorite = id % 2L == 0L,
        imagePath = "/data/cards/$id.jpg",
        sourceUri = "content://example/document/$id",
        rawText = rawText,
        createdAt = 1_000L + id,
        updatedAt = 2_000L + id,
    )

    private fun repoWith(vararg cards: BusinessCard) = FakeCardRepository().apply {
        cards.forEach { this.cards[it.id] = it }
    }

    @Test
    fun `파서가 아직 버전 1이면 아무것도 하지 않아요`() = runTest {
        val repo = repoWith(card(1, "김 가 람"))
        val settings = FakeSettingsRepository()
        val parser = FakeParser(version = 1, rule = spacingRule)

        val result = ExistingCardRefresher(repo, settings, parser).refresh()

        assertFalse(result.needed)
        assertTrue(parser.refineCalls.isEmpty())
        assertTrue(repo.updateOcrCalls.isEmpty())
        assertTrue(settings.savedParserVersions.isEmpty())
        assertEquals("김 가 람", repo.cards.getValue(1).name)
    }

    @Test
    fun `기본 파서(버전 1 기본 구현)도 아무것도 하지 않아요`() = runTest {
        val repo = repoWith(card(1, "김 가 람"))
        val settings = FakeSettingsRepository()

        ExistingCardRefresher(repo, settings, SimpleParser).refresh()

        assertTrue(repo.updateOcrCalls.isEmpty())
        assertTrue(settings.savedParserVersions.isEmpty())
    }

    @Test
    fun `버전이 오르면 모든 명함에 정리를 적용하고 바뀐 명함만 저장한 뒤 버전을 저장해요`() = runTest {
        val changed = card(1, "김 가 람", company = "주식회사 가상 누리", address = "서울 江南區 테헤란로 1")
        val untouched = card(2, "이도윤", company = "(주)예시상사", address = "서울 강남구 테헤란로 2")
        val repo = repoWith(changed, untouched)
        val settings = FakeSettingsRepository()
        val parser = FakeParser(version = 2, rule = spacingRule)

        val result = ExistingCardRefresher(repo, settings, parser).refresh()

        assertEquals(listOf("원문 1", "원문 2"), parser.refineCalls)
        assertEquals(listOf(1L), repo.updateOcrCalls)
        val saved = repo.cards.getValue(1)
        assertEquals("김가람", saved.name)
        assertEquals("주식회사 가상누리", saved.company)
        assertEquals("서울 강남구 테헤란로 1", saved.address)
        // OCR 원문·사본 경로·메모·즐겨찾기·등록/수정 시각은 그대로예요.
        assertEquals(changed.rawText, saved.rawText)
        assertEquals(changed.imagePath, saved.imagePath)
        assertEquals(changed.memo, saved.memo)
        assertEquals(changed.favorite, saved.favorite)
        assertEquals(changed.createdAt, saved.createdAt)
        assertEquals(changed.updatedAt, saved.updatedAt)
        assertEquals(untouched, repo.cards.getValue(2))
        assertEquals(listOf(2), settings.savedParserVersions)
        assertEquals(ExistingCardRefresher.Result(needed = true, total = 2, changed = 1, versionSaved = true), result)
    }

    @Test
    fun `이미 정리한 버전이면 다시 하지 않고, 다시 돌아도 멱등이라 바뀌는 것이 없어요`() = runTest {
        val repo = repoWith(card(1, "김 가 람", company = "주식회사 가상 누리"))
        val settings = FakeSettingsRepository()
        val parser = FakeParser(version = 2, rule = spacingRule)
        ExistingCardRefresher(repo, settings, parser).refresh()
        val afterFirst = repo.cards.getValue(1)
        repo.updateOcrCalls.clear()
        parser.refineCalls.clear()

        // 저장된 버전이 같으면 새 실행에서도 정리하지 않아요.
        val skipped = ExistingCardRefresher(repo, settings, parser).refresh()
        assertFalse(skipped.needed)
        assertTrue(parser.refineCalls.isEmpty())

        // 버전 저장 전에 앱이 꺼진 경우(저장된 버전이 그대로): 다시 돌아도 이미 정리한 값은 바뀌지 않아요.
        val restarted = FakeSettingsRepository(parserVersion = 1)
        val again = ExistingCardRefresher(repo, restarted, parser).refresh()
        assertEquals(1, again.total)
        assertEquals(0, again.changed)
        assertTrue(repo.updateOcrCalls.isEmpty())
        assertEquals(afterFirst, repo.cards.getValue(1))
        assertEquals(listOf(2), restarted.savedParserVersions)
    }

    @Test
    fun `정리 규칙이 명함 하나에서 실패해도 나머지를 정리하고 버전을 저장해요`() = runTest {
        val repo = repoWith(card(1, "김 가 람"), card(2, "박 서 연", rawText = "깨진 원문"), card(3, "류 시 안"))
        val settings = FakeSettingsRepository()
        val logs = mutableListOf<String>()
        val parser = FakeParser(version = 2) { fields, raw ->
            if (raw == "깨진 원문") throw IllegalArgumentException("가상 파서 오류")
            spacingRule(fields, raw)
        }

        val result = ExistingCardRefresher(repo, settings, parser, log = { message, _ -> logs += message }).refresh()

        assertEquals(listOf(1L, 3L), repo.updateOcrCalls)
        assertEquals("박 서 연", repo.cards.getValue(2).name)
        assertEquals(1, result.refineFailed)
        // 같은 입력이면 다시 해도 같은 오류라서 버전은 저장해요(다음 실행마다 되풀이하지 않게).
        assertEquals(listOf(2), settings.savedParserVersions)
        assertTrue(logs.any { "id=2" in it })
    }

    @Test
    fun `저장이 실패한 명함이 있으면 나머지는 정리하되 버전은 저장하지 않아 다음 실행에서 다시 해요`() = runTest {
        val repo = repoWith(card(1, "김 가 람"), card(2, "박 서 연"), card(3, "류 시 안"), card(4, "정 민 준"))
        repo.failUpdateOcrIds += 2L
        repo.failGetCardIds += 4L
        val settings = FakeSettingsRepository()
        val parser = FakeParser(version = 2, rule = spacingRule)

        val result = ExistingCardRefresher(repo, settings, parser).refresh()

        assertEquals(listOf(1L, 3L), repo.updateOcrCalls)
        assertEquals("류시안", repo.cards.getValue(3).name)
        assertEquals(2, result.storageFailed)
        assertFalse(result.versionSaved)
        assertTrue(settings.savedParserVersions.isEmpty())

        // 다음 실행: 저장이 되면 남은 명함을 정리하고 버전을 저장해요.
        repo.failUpdateOcrIds.clear()
        repo.failGetCardIds.clear()
        repo.updateOcrCalls.clear()
        ExistingCardRefresher(repo, settings, parser).refresh()
        assertEquals(listOf(2L, 4L), repo.updateOcrCalls)
        assertEquals(listOf(2), settings.savedParserVersions)
    }

    @Test
    fun `버전 저장이 실패해도 던지지 않고 다음 실행에서 다시 해요`() = runTest {
        val repo = repoWith(card(1, "김 가 람"))
        val settings = FakeSettingsRepository().apply { parserVersionSaveError = { IllegalStateException("가상 저장 오류") } }

        val result = ExistingCardRefresher(repo, settings, FakeParser(version = 2, rule = spacingRule)).refresh()

        assertEquals(1, result.changed)
        assertFalse(result.versionSaved)
        assertEquals(0, settings.value.parserVersion)
    }

    @Test
    fun `설정이나 목록을 읽지 못하면 아무것도 바꾸지 않고 던지지 않아요`() = runTest {
        val repo = repoWith(card(1, "김 가 람"))
        val settings = FakeSettingsRepository().apply { currentError = { IllegalStateException("가상 읽기 오류") } }

        val result = ExistingCardRefresher(repo, settings, FakeParser(version = 2, rule = spacingRule)).refresh()

        assertTrue(result.needed)
        assertTrue(repo.updateOcrCalls.isEmpty())
        assertTrue(settings.savedParserVersions.isEmpty())
    }

    @Test
    fun `값이 있던 연락처는 바꾸지 않고 빈 연락처만 스캔과 같은 형식으로 채워요`() = runTest {
        val repo = repoWith(card(1, "김가람", mobile = "010-0000-1111", email = ""))
        val parser = FakeParser(version = 2) { fields, _ ->
            fields.copy(mobile = "010-0000-9999", email = " garam@example.com ", fax = "0200001234")
        }

        ExistingCardRefresher(repo, FakeSettingsRepository(), parser).refresh()

        val saved = repo.cards.getValue(1)
        assertEquals("010-0000-1111", saved.mobile)
        assertEquals("garam@example.com", saved.email)
        assertEquals("02-0000-1234", saved.fax)
    }

    @Test
    fun `값이 있던 필드를 빈 값으로 지우지 않아요`() = runTest {
        val repo = repoWith(card(1, "김가람", company = "가상누리", address = "서울 강남구"))
        val parser = FakeParser(version = 2) { fields, _ -> fields.copy(name = "", company = "  ", address = "서울시 강남구") }

        ExistingCardRefresher(repo, FakeSettingsRepository(), parser).refresh()

        val saved = repo.cards.getValue(1)
        assertEquals("김가람", saved.name)
        assertEquals("가상누리", saved.company)
        assertEquals("서울시 강남구", saved.address)
    }

    @Test
    fun `정리해도 영문 이름은 그대로예요`() {
        val card = BusinessCard(name = "홍 길동", nameEn = "Hong Gildong")
        val existing = ExistingCardRefresher.fieldsOf(card)
        assertEquals("Hong Gildong", existing.nameEn)
        val refined = ExistingCardRefresher.guarded(existing, ParsedCardFields(name = "홍길동"))
        assertEquals(ParsedCardFields(name = "홍길동", nameEn = "Hong Gildong"), refined)
        assertEquals("Hong Gildong", ScanRules.normalized(existing).nameEn)
        assertEquals("Hong Gildong", ScanRules.mergeOcrFields(card, ParsedCardFields(name = "홍길동")).nameEn)
        assertEquals("Gildong Hong", ScanRules.mergeOcrFields(card, ParsedCardFields(nameEn = " Gildong Hong ")).nameEn)
    }

    @Test
    fun `guarded는 refine이 바꾸지 않은 필드를 다듬지 않아요`() {
        // 사용자가 손으로 넣은 형식(공백 포함 번호)은 refine이 그대로 두면 그대로예요.
        val existing = ParsedCardFields(name = " 김가람 ", phone = "02 0000 1234")
        assertEquals(existing, ExistingCardRefresher.guarded(existing, existing))
    }

    @Test
    fun `runOnce는 프로세스에서 한 번만 정리하고, 동시에 불려도 한 번만 돌아요`() = runTest {
        val repo = repoWith(card(1, "김 가 람"))
        val settings = FakeSettingsRepository()
        val parser = FakeParser(version = 2, rule = spacingRule)
        val refresher = ExistingCardRefresher(repo, settings, parser)

        listOf(async { refresher.runOnce() }, async { refresher.runOnce() }).awaitAll()
        // 같은 실행 안에서는 저장된 버전과 상관없이 다시 하지 않아요(스캔을 늦추지 않게).
        settings.setParserVersion(0)
        refresher.runOnce()

        assertEquals(1, parser.refineCalls.size)
        assertEquals(listOf(2, 0), settings.savedParserVersions)
    }

    @Test
    fun `runOnce는 예상 못 한 오류를 삼키고 스캔을 막지 않아요`() = runTest {
        val parser = object : CardParser {
            override fun parse(result: OcrResult) = ParsedCardFields()
            override val version: Int get() = throw IllegalStateException("가상 오류")
        }
        ExistingCardRefresher(repoWith(card(1, "김 가 람")), FakeSettingsRepository(), parser).runOnce()
    }

    @Test
    fun `스캔 직렬화 안에서 첫 스캔 전에 한 번만 정리하고 스캔과 겹치지 않아요`() = runTest {
        val events = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        val repo = repoWith(card(1, "김 가 람"))
        val parser = FakeParser(version = 2) { fields, raw ->
            events += "정리"
            spacingRule(fields, raw)
        }
        val refresher = ExistingCardRefresher(repo, FakeSettingsRepository(), parser)
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        // DefaultCardScanner와 같은 연결: 스캔 잠금 안에서 정리 → 스캔
        val runner = CoalescingScanRunner(scope) { force ->
            refresher.runOnce()
            events += "스캔 시작($force)"
            if (!force) gate.await()
            events += "스캔 끝($force)"
        }

        val first = runner.submit(force = false)
        runCurrent()
        val second = runner.submit(force = true)
        runCurrent()
        assertEquals(listOf("정리", "스캔 시작(false)"), events)

        gate.complete(Unit)
        advanceUntilIdle()
        first.await()
        second.await()
        assertEquals(listOf("정리", "스캔 시작(false)", "스캔 끝(false)", "스캔 시작(true)", "스캔 끝(true)"), events)
    }
}
