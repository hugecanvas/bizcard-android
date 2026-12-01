package com.jplee.bizcard.ui.theme

/**
 * 청자 디자인(v1.2)의 색. 값은 0xAARRGGBB예요.
 * Compose에 의존하지 않아서 글자와 배경의 대비를 JVM 단위 테스트(ColorContrastTest)로 확인해요.
 * 머리글 색을 바꾸면 res/values(-night)/colors.xml의 window_background도 함께 바꿔요.
 */
class Palette(
    /** 짙은 머리글 */
    val header: Long,
    val onHeader: Long,
    val onHeaderMuted: Long,
    /** 머리글 위 검색창과 동그란 버튼 */
    val headerField: Long,
    val onHeaderField: Long,
    val headerStar: Long,
    /** 흰 시트 */
    val sheet: Long,
    /** 설정처럼 카드를 올려놓는 바탕 */
    val page: Long,
    /** [page] 위의 카드 */
    val card: Long,
    val text: Long,
    val textMuted: Long,
    val divider: Long,
    /** 주요 버튼과 강조 글자 */
    val primary: Long,
    val onPrimary: Long,
    /** 옅은 버튼 */
    val tonal: Long,
    val onTonal: Long,
    val photoBorder: Long,
    val fieldBorder: Long,
    /** 시트 위의 즐겨찾기 별 */
    val star: Long,
    /** "확인 필요" */
    val attention: Long,
    val attentionContainer: Long,
    val attentionField: Long,
    val attentionBorder: Long,
    /** 진행 막대의 빈 부분 */
    val progressTrack: Long,
    /** 정렬 전환 버튼 */
    val toggle: Long,
    val toggleSelected: Long,
    val onToggleSelected: Long,
    /** 아래쪽 알림 */
    val snackbar: Long,
    val onSnackbar: Long,
    val snackbarAction: Long,
    /** 상세 화면 명함 사진의 그림자 */
    val cardShadow: Long,
    val error: Long,
    val onError: Long,
    val errorContainer: Long,
    val onErrorContainer: Long,
) {
    companion object {
        val Light = Palette(
            header = 0xFF0D4A45, onHeader = 0xFFFFFFFF, onHeaderMuted = 0xFFBFE0D5,
            headerField = 0xFF1B5F58, onHeaderField = 0xFFD6ECE5, headerStar = 0xFFFFB48A,
            sheet = 0xFFFFFFFF, page = 0xFFE6F1ED, card = 0xFFFFFFFF,
            text = 0xFF0F2421, textMuted = 0xFF4A625C, divider = 0xFFE1EDE8,
            primary = 0xFF11645C, onPrimary = 0xFFFFFFFF, tonal = 0xFFDCEFE8, onTonal = 0xFF11645C,
            photoBorder = 0xFFD5E5DF, fieldBorder = 0xFFC5DAD2, star = 0xFFD9541E,
            attention = 0xFFA93C0D, attentionContainer = 0xFFFFE9DC, attentionField = 0xFFFFF8F3, attentionBorder = 0xFFD9541E,
            progressTrack = 0xFFA9D5C7, toggle = 0xFFE6F1ED, toggleSelected = 0xFFFFFFFF, onToggleSelected = 0xFF11645C,
            snackbar = 0xFF0F2421, onSnackbar = 0xFFFFFFFF, snackbarAction = 0xFFFFB48A, cardShadow = 0xFF08332F,
            error = 0xFFBA1A1A, onError = 0xFFFFFFFF, errorContainer = 0xFFFFDAD6, onErrorContainer = 0xFF410002,
        )

        val Dark = Palette(
            header = 0xFF0B2C28, onHeader = 0xFFE3F0EC, onHeaderMuted = 0xFF9DC7BA,
            headerField = 0xFF173E39, onHeaderField = 0xFFB9D6CD, headerStar = 0xFFFF9A66,
            sheet = 0xFF101B19, page = 0xFF0B1412, card = 0xFF172522,
            text = 0xFFE3F0EC, textMuted = 0xFF9DB5AE, divider = 0xFF22322E,
            primary = 0xFF9AD6C6, onPrimary = 0xFF06332E, tonal = 0xFF1E3A35, onTonal = 0xFF9AD6C6,
            photoBorder = 0xFF2E423D, fieldBorder = 0xFF3A524C, star = 0xFFFF9A66,
            attention = 0xFFFFB48A, attentionContainer = 0xFF4A2A1A, attentionField = 0xFF2A1C14, attentionBorder = 0xFFFF9A66,
            progressTrack = 0xFF2B4A44, toggle = 0xFF1A2825, toggleSelected = 0xFF2B4A44, onToggleSelected = 0xFFCDEFE5,
            snackbar = 0xFFE3F0EC, onSnackbar = 0xFF0F2421, snackbarAction = 0xFFA93C0D, cardShadow = 0xFF061A17,
            error = 0xFFFFB4AB, onError = 0xFF690005, errorContainer = 0xFF93000A, onErrorContainer = 0xFFFFDAD6,
        )
    }
}
