package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.CardParser
import com.jplee.bizcard.domain.model.OcrResult
import com.jplee.bizcard.domain.model.ParsedCardFields

/**
 * [임시 구현 - parser 담당이 실제 명함 텍스트 파서로 교체해요]
 */
object ParserModule {
    fun provideCardParser(): CardParser = PlaceholderCardParser()
}

private class PlaceholderCardParser : CardParser {
    override fun parse(result: OcrResult): ParsedCardFields =
        ParsedCardFields(name = result.lines.firstOrNull()?.text.orEmpty())
}
