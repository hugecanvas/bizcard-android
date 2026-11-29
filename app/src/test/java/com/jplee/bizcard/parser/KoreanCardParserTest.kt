package com.jplee.bizcard.parser

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** 공유 케이스(sharedTest의 ParserCases)를 JVM(OpenJDK 정규식)에서 하나씩 검증해요. 기기에서는 KoreanCardParserDeviceTest. */
@RunWith(Parameterized::class)
class KoreanCardParserTest(private val case: ParserCases.Case) {
    @Test fun parsesCard() {
        assertEquals(case.expected, ParserModule.provideCardParser().parse(case.toOcrResult()))
    }

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{index}: {0}")
        fun cards(): List<ParserCases.Case> = ParserCases.all
    }
}
