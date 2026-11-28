package com.jplee.bizcard.parser

import com.jplee.bizcard.domain.CardParser

object ParserModule {
    fun provideCardParser(): CardParser = KoreanCardParser()
}
