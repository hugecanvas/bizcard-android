package com.jplee.bizcard.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class RoutesTest {

    @Test
    fun `폴더가 없으면 온보딩, 있으면 목록에서 시작한다`() {
        assertEquals("onboarding", Routes.startRoute(null))
        assertEquals("cards", Routes.startRoute("content://com.android.externalstorage.documents/tree/primary%3APictures"))
    }

    @Test
    fun `상세와 편집 route`() {
        assertEquals("card/{id}", Routes.CARD_DETAIL)
        assertEquals("card/{id}/edit", Routes.CARD_EDIT)
        assertEquals("card/42", Routes.cardDetail(42))
        assertEquals("card/42/edit", Routes.cardEdit(42))
        assertEquals("settings", Routes.SETTINGS)
    }
}
