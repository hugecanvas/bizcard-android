package com.jplee.bizcard.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DocumentKeysTest {

    private val authority = "com.android.externalstorage.documents"

    /** "primary:Pictures/명함" 을 android.net.Uri.encode 한 값 */
    private val encodedCardsFolder = "primary%3APictures%2F%EB%AA%85%ED%95%A8"

    @Test
    fun `tree 기반 URI를 tree와 무관한 키로 바꿔요`() {
        val treeBased = "content://$authority/tree/$encodedCardsFolder/document/$encodedCardsFolder%2Fa.jpg"
        assertEquals("content://$authority/document/$encodedCardsFolder%2Fa.jpg", DocumentKeys.normalize(treeBased))
    }

    @Test
    fun `상위 폴더와 하위 폴더에서 본 같은 파일은 같은 키예요`() {
        val underCards = "content://$authority/tree/$encodedCardsFolder/document/$encodedCardsFolder%2Fa.jpg"
        val underPictures = "content://$authority/tree/primary%3APictures/document/$encodedCardsFolder%2Fa.jpg"
        assertEquals(DocumentKeys.normalize(underCards), DocumentKeys.normalize(underPictures))
        assertEquals(
            DocumentKeys.documentKey(authority, "primary:Pictures/명함/a.jpg"),
            DocumentKeys.normalize(underPictures),
        )
    }

    @Test
    fun `키는 android Uri encode와 같은 규칙으로 인코딩해요`() {
        assertEquals(
            "content://$authority/document/primary%3APictures%2F%EB%AA%85%ED%95%A8%2Fa%20b%2Bc.jpg",
            DocumentKeys.documentKey(authority, "primary:Pictures/명함/a b+c.jpg"),
        )
        assertEquals("AZaz09_-!.~'()*", DocumentKeys.encode("AZaz09_-!.~'()*"))
        assertEquals("%F0%9F%93%87", DocumentKeys.encode("📇")) // 4바이트 문자(이모지)
    }

    @Test
    fun `정규화는 여러 번 해도 같고 소문자 퍼센트 인코딩도 같은 키가 돼요`() {
        val key = DocumentKeys.documentKey(authority, "primary:Pictures/명함/a.jpg")
        assertEquals(key, DocumentKeys.normalize(key))
        assertEquals(key, DocumentKeys.normalize(DocumentKeys.normalize(key)!!))
        val lowerHex = "content://$authority/document/primary%3aPictures%2f%eb%aa%85%ed%95%a8%2fa.jpg"
        assertEquals(key, DocumentKeys.normalize(lowerHex))
    }

    @Test
    fun `문서 id 저장소 파일 이름을 꺼내요`() {
        val key = DocumentKeys.documentKey(authority, "primary:Pictures/명함/IMG_0001.jpg")
        assertEquals("primary:Pictures/명함/IMG_0001.jpg", DocumentKeys.documentIdOf(key))
        assertEquals(authority, DocumentKeys.authorityOf(key))
        assertEquals("IMG_0001.jpg", DocumentKeys.fileNameOf(key))
        assertEquals("", DocumentKeys.fileNameOf("content://com.android.providers.media.documents/document/image%3A42"))
    }

    @Test
    fun `해석할 수 없는 값은 null이에요`() {
        assertNull(DocumentKeys.normalize("content://$authority/tree/$encodedCardsFolder")) // 폴더 자체
        assertNull(DocumentKeys.normalize("file:///data/cards/a.jpg"))
        assertNull(DocumentKeys.normalize("content://$authority"))
        assertNull(DocumentKeys.normalize("content://$authority/document/"))
        assertNull(DocumentKeys.normalize("아무 문자열"))
    }

    @Test
    fun `디코드는 더하기를 공백으로 바꾸지 않고 잘못된 퍼센트는 그대로 둬요`() {
        assertEquals("a+b", DocumentKeys.decode("a+b"))
        assertEquals("100%", DocumentKeys.decode("100%"))
        assertEquals("%zz", DocumentKeys.decode("%zz"))
        assertEquals("명함", DocumentKeys.decode("%EB%AA%85%ED%95%A8"))
    }
}
