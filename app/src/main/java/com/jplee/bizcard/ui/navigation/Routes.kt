package com.jplee.bizcard.ui.navigation

/** 문자열 기반 내비게이션 route 모음이에요. */
object Routes {
    const val ONBOARDING = "onboarding"
    const val CARDS = "cards"
    const val SETTINGS = "settings"
    const val DUPLICATES = "duplicates"

    /** 저장된 명함을 다시 확인해 찾은 값 고르기(v1.2) */
    const val SUGGESTIONS = "suggestions"

    const val ARG_ID = "id"
    const val CARD_DETAIL = "card/{$ARG_ID}"
    const val CARD_EDIT = "card/{$ARG_ID}/edit"

    fun cardDetail(id: Long): String = "card/$id"

    fun cardEdit(id: Long): String = "card/$id/edit"

    /** 폴더가 아직 지정되지 않았으면 온보딩, 아니면 명함 목록에서 시작해요. */
    fun startRoute(folderUri: String?): String = if (folderUri == null) ONBOARDING else CARDS
}
