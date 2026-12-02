package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.CompanyNames
import com.jplee.bizcard.domain.model.CardAnalysis
import com.jplee.bizcard.domain.model.CardReview
import com.jplee.bizcard.domain.model.ParsedCardFields
import com.jplee.bizcard.domain.model.ReviewField
import com.jplee.bizcard.parser.ParserDictionaries as Dict

/**
 * 고른 이름·회사를 마무리해요(v1.2).
 * 1. 한글 이름과 같은 사람의 영문 이름이 적혀 있으면 [ParsedCardFields.nameEn]에 넣어요.
 * 2. 이름이 영문뿐이고 주소가 한국이면 한글로 바꾸고 원래 영문은 [ParsedCardFields.nameEn]에 남겨요.
 *    한국 이름으로 읽을 수 없으면(외국인) 영문 이름 그대로예요.
 * 3. 글자를 제대로 읽었는지 확실하지 않은 칸([CardAnalysis.rereadFields])을 정해요. scan이 사진을 다시 읽어 확인해요.
 * 4. 여러 이름으로 읽히는 영문처럼 다시 읽어도 알 수 없는 칸([CardReview.fields])과 다른 후보를 정해요.
 *
 * 기준값은 실제 명함에서 맞은 명함과 틀린 명함의 점수 분포를 비교해 정했어요.
 */
internal object NameReview {

    private const val SURE_NAME_SCORE = 6.5
    private const val SURE_NAME_MARGIN = 2.0
    private const val SURE_NAME_CONFIDENCE = 0.35f
    private const val SURE_COMPANY_SCORE = 3.0
    private const val SURE_COMPANY_MARGIN = 1.0
    private const val SURE_COMPANY_CONFIDENCE = 0.6f

    /** 다른 후보로 보여 줄 최소 점수 */
    private const val NAME_CANDIDATE_SCORE = 4.0
    private const val COMPANY_CANDIDATE_SCORE = 0.5

    /**
     * @param fromHanja 한자로 인쇄한 줄에서 읽은 칸(v1.3). 붓글씨 한자는 맞게 읽어도 신뢰도가 낮고 다시 읽어도 확인할 수 없어서,
     *   늘 확인이 필요하다고 표시해요. 다른 후보에는 한글로 읽은 값이 남아요.
     */
    fun review(fields: ParsedCardFields, picked: NameCompanyPicker.Picked, fromHanja: Set<ReviewField> = emptySet()): CardAnalysis {
        val unsure = mutableSetOf<ReviewField>()
        val nameCandidates = mutableListOf<String>()
        var result = fields

        if (Dict.isAllHangul(fields.name)) {
            val written = picked.english.map { it to RomanNames.match(it.text, fields.name) }
                .filter { (_, match) -> match != RomanNames.Match.NONE }.maxByOrNull { (_, match) -> match }
            if (written != null) {
                result = result.copy(nameEn = written.first.text)
                if (written.second == RomanNames.Match.SURNAME) {
                    // 성씨는 맞는데 이름이 다르면 한글이나 영문 가운데 하나를 잘못 읽은 거예요.
                    unsure += ReviewField.NAME
                    val surname = RomanNames.surnameOf(fields.name)
                    nameCandidates += RomanNames.toHangul(written.first.text).map { it.hangul }
                        .filter { RomanNames.surnameOf(it) == surname }.take(2)
                }
            }
        } else if (isLatin(fields.name) && isKoreanAddress(fields.address)) {
            val candidates = RomanNames.toHangul(fields.name)
            if (candidates.isNotEmpty()) {
                result = result.copy(name = candidates[0].hangul, nameEn = fields.name)
                nameCandidates += candidates.drop(1).take(CardReview.MAX_CANDIDATES - 1).map { it.hangul }
                if (!RomanNames.isClear(candidates)) unsure += ReviewField.NAME
            }
        }
        nameCandidates += picked.names.filter { it.score >= NAME_CANDIDATE_SCORE && it.value !in fields.name }
            .map { compactHangulSpaces(it.value) }
        val companyCandidates = picked.companies
            .filter { it.score >= COMPANY_CANDIDATE_SCORE && it.row !== picked.name?.row }
            .map { normalizeCompany(it.value) }
            .filterNot { CompanyNames.isSame(it, result.company) }
        val reread = rereadFields(result, picked)
        unsure += fromHanja
        return CardAnalysis(
            fields = result,
            review = CardReview(
                fields = unsure,
                nameCandidates = candidates(result.name, nameCandidates),
                companyCandidates = candidates(result.company, companyCandidates),
            ),
            rereadFields = reread - fromHanja,
            keepFields = fromHanja,
        )
    }

    /** 다시 읽어 볼 칸. 연락처가 없으면 명함이 아닐 때가 많아 다시 읽지 않아요. */
    private fun rereadFields(fields: ParsedCardFields, picked: NameCompanyPicker.Picked): Set<ReviewField> {
        if (listOf(fields.mobile, fields.phone, fields.fax, fields.email).all(String::isBlank)) return emptySet()
        val result = mutableSetOf<ReviewField>()
        if (fields.name.isBlank() || ReviewField.NAME !in picked.sure && picked.name?.let { isUnsureName(it, picked.names) } == true) {
            result += ReviewField.NAME
        }
        if (fields.company.isBlank() || ReviewField.COMPANY !in picked.sure && picked.company?.let { isUnsureCompany(it, picked) } == true) {
            result += ReviewField.COMPANY
        }
        return result
    }

    fun isUnsureName(name: NameCompanyPicker.Name, names: List<NameCompanyPicker.Name>): Boolean {
        // 영문·한자 이름은 점수 기준이 달라서 글자의 신뢰도만 봐요.
        if ((name.row.confidence ?: 1f) < SURE_NAME_CONFIDENCE) return true
        if (!Dict.isAllHangul(name.value)) return false
        // 넓게 띄운 이름에서 한 글자를 빠뜨리면 두 글자 이름처럼 보여요.
        if (name.value.length == 2 || name.score < SURE_NAME_SCORE) return true
        val rival = names.filter { it.value !in name.value && name.value !in it.value }.maxOfOrNull { it.score } ?: return false
        return name.score - rival < SURE_NAME_MARGIN
    }

    fun isUnsureCompany(company: NameCompanyPicker.Company, picked: NameCompanyPicker.Picked): Boolean {
        if ((company.row.confidence ?: 1f) < SURE_COMPANY_CONFIDENCE || company.score < SURE_COMPANY_SCORE) return true
        val rival = picked.companies.filter { it !== company && it.row !== picked.name?.row }.maxOfOrNull { it.score } ?: return false
        return company.score - rival < SURE_COMPANY_MARGIN
    }

    /** 한글이 있으면 국내 주소로 봐요(외국 주소는 한글로 적지 않아요). 로마자 주소는 한국 행정구역인지 확인해요. */
    private fun isKoreanAddress(address: String): Boolean = Dict.containsHangul(address) || EnglishAddress.isKorean(address)

    private fun isLatin(name: String): Boolean = name.any { it in 'A'..'Z' || it in 'a'..'z' } && !Dict.containsHangul(name)

    private fun candidates(value: String, others: List<String>): List<String> =
        others.filter { it.isNotBlank() && it != value }.distinct().take(CardReview.MAX_CANDIDATES)
}
