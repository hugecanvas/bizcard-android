package com.jplee.bizcard.parser

/** 한국 명함 파서가 쓰는 사전과 공용 정규식. 순수 Kotlin(안드로이드 의존 없음). */
internal object ParserDictionaries {

    /** 한국어/약어 직함 (토큰 단위로 정확히 일치해야 해요). */
    val KOREAN_TITLES: Set<String> = setOf(
        "대표이사", "대표", "회장", "부회장", "사장", "부사장", "전무", "전무이사", "상무", "상무이사",
        "이사", "이사장", "이사대우", "감사", "고문", "본부장", "사업부장", "실장", "센터장", "연구소장", "소장",
        "팀장", "파트장", "그룹장", "부서장", "지점장", "지사장", "점장", "공장장", "국장", "처장",
        "원장", "부원장", "대표원장", "부장", "차장", "과장", "대리", "주임", "사원", "계장", "팀원", "인턴",
        "부장대우", "차장대우", "과장대우", "실장대우",
        "선임", "책임", "수석", "연구원", "선임연구원", "책임연구원", "수석연구원", "주임연구원", "전임연구원",
        "연구위원", "전문위원", "위원", "위원장", "매니저", "선임매니저", "책임매니저", "수석매니저",
        "프로", "리더", "파트너", "변호사", "대표변호사", "세무사", "대표세무사", "회계사", "대표회계사",
        "노무사", "변리사", "법무사", "관세사", "행정사", "건축사", "감정평가사", "의사", "약사", "한의사",
        "교수", "부교수", "조교수", "겸임교수", "명예교수", "박사", "총장", "학장", "교장", "교감",
        "디자이너", "수석디자이너", "책임디자이너", "선임디자이너", "엔지니어", "수석엔지니어",
        "컨설턴트", "대표컨설턴트", "개발자", "기자", "작가", "강사", "주무관", "사무관", "서기관",
    )

    /** 영문 직함 단어 (소문자). 줄/토큰 안에 이 단어가 있으면 직함으로 봐요. */
    val ENGLISH_TITLE_WORDS: Set<String> = setOf(
        "ceo", "cto", "cfo", "coo", "cio", "cmo", "cso", "cpo", "cdo", "vp", "svp", "evp", "md", "pd",
        "president", "chairman", "chairwoman", "founder", "co-founder", "cofounder", "owner", "partner",
        "principal", "director", "manager", "engineer", "designer", "developer", "programmer", "architect",
        "analyst", "consultant", "specialist", "officer", "executive", "lead", "leader", "head",
        "researcher", "scientist", "professor", "attorney", "lawyer", "accountant", "representative",
        "assistant", "associate", "intern", "coordinator", "administrator", "planner", "marketer",
        "producer", "advisor", "adviser", "strategist", "technician", "supervisor", "agent", "editor",
        "reporter", "counsel", "secretary",
    )

    /** 영문 부서 단어 (소문자) */
    val ENGLISH_DEPT_WORDS: Set<String> = setOf(
        "dept", "dept.", "department", "division", "div.", "team", "center", "centre", "lab", "laboratory",
        "unit", "bureau",
    )

    /** 흔한 성씨 (가점 큼) */
    val COMMON_SURNAMES: Set<Char> = (
        "김이박최정강조윤장임한오서신권황안송류유홍전고문양손배백허남심노하곽성차주우구민진나지엄채원천방공현함" +
            "변염여추도소석선설마길연위표명기반왕금옥육인맹제모"
        ).toSet()

    /** 드문 성씨 (가점 작음) */
    val RARE_SURNAMES: Set<Char> = "탁국어은편용예경봉사부가복태목형계피두감음빈동온호범좌팽승간상시갈단견당라랑로뢰루리묵미순아애야엽영운즙창초춘판평풍학해화환".toSet()

    val COMPOUND_SURNAMES: Set<String> = setOf("남궁", "황보", "제갈", "선우", "독고", "사공", "서문", "동방")

    /** 이 접미사로 끝나면 부서 (접미사보다 길어야 해요). */
    val DEPT_SUFFIXES_STRONG: List<String> = listOf(
        "사업본부", "사업부", "연구소", "연구실", "사업단", "본부", "센터", "그룹", "파트", "랩", "팀",
    )

    /** 이름과 헷갈릴 수 있는 한 글자 부서 접미사 */
    val DEPT_SUFFIXES_WEAK: List<String> = listOf("부", "실", "과", "국", "처", "단")

    /** 부서 이름 앞부분으로 흔한 단어 (이름 후보에서 빼고, 부서 앞 토큰으로 합쳐요). */
    val DEPT_WORD_PREFIXES: List<String> = listOf(
        "기획", "전략", "영업", "인사", "총무", "재무", "회계", "경리", "관리", "기술", "개발", "연구", "홍보",
        "마케팅", "구매", "생산", "품질", "감사", "비서", "법무", "경영", "지원", "고객", "사업", "해외", "국내",
        "디자인", "설계", "시설", "안전", "정보", "전산", "보안", "교육", "상품", "물류", "정책", "대외", "협력",
        "운영", "서비스", "플랫폼", "데이터", "솔루션", "신사업", "글로벌", "제품", "콘텐츠", "미디어", "브랜드",
    )

    /** 이름이 될 수 없는 흔한 단어 */
    val NAME_STOPWORDS: Set<String> = setOf(
        "주소", "전화", "팩스", "휴대폰", "핸드폰", "휴대전화", "이메일", "메일", "홈페이지", "본사", "지사", "지점",
        "공장", "사무소", "사무실", "연락처", "명함", "고객", "담당", "직통", "대표번호", "대표전화",
        "서울", "부산", "대구", "인천", "광주", "대전", "울산", "세종", "경기", "강원", "충북", "충남", "전북",
        "전남", "경북", "경남", "제주", "대한민국", "한국", "코리아", "감사합니다", "사업자", "등록번호",
        "주식회사", "유한회사", "재단법인", "사단법인", "빌딩", "타워",
    )

    /** 회사 이름 끝에 흔한 말 (이름 후보에서 빼요). */
    val COMPANY_NAME_SUFFIXES: List<String> = listOf(
        "상사", "물산", "전자", "건설", "산업", "테크", "기술", "소프트", "시스템", "솔루션", "네트웍스", "통신",
        "제약", "화학", "은행", "증권", "보험", "병원", "의원", "약국", "학교", "대학교", "협회", "재단", "공사",
        "공단", "컴퍼니", "코리아", "랩스", "스튜디오", "미디어", "엔터", "디자인", "푸드", "무역", "유통",
    )

    /** 회사 도메인으로 보지 않는 무료 메일 도메인 */
    val FREE_MAIL_DOMAINS: Set<String> = setOf(
        "gmail", "naver", "daum", "hanmail", "kakao", "nate", "hotmail", "outlook", "yahoo", "icloud", "live",
    )

    /** 회사 표기 (주식회사, (주), Co., Ltd., Inc. 등) */
    val COMPANY_MARKER = Regex(
        """\(\s*주\s*\)|㈜|㈱|[(（]\s*株\s*[)）]|株式會社|有限會社|주식회사|유한회사|유한책임회사|합자회사|합명회사|재단법인|사단법인|""" +
            """\(\s*[재사유]\s*\)|(?:법무|세무|회계|특허|노무|감정평가|의료|학교|사회복지)법인|""" +
            """(?i:(?<![a-z])(?:co\s*\.?\s*,?\s*ltd\.?|co\.|ltd\.?|inc\.?|corp\.?|corporation|company|group|""" +
            """holdings|llc|plc|gmbh|limited|llp)(?![a-z]))""",
    )

    fun isHangul(c: Char): Boolean = c in '가'..'힣'

    fun containsHangul(s: String): Boolean = s.any { isHangul(it) }

    fun isAllHangul(s: String): Boolean = s.isNotEmpty() && s.all { isHangul(it) }

    /** 토큰 양끝의 문장부호를 떼요. */
    fun stripPunct(token: String): String = token.trim { !it.isLetterOrDigit() && it != '&' && it != '+' }

    fun isTitleToken(token: String): Boolean {
        val t = stripPunct(token)
        if (t.isEmpty()) return false
        return t in KOREAN_TITLES || t.lowercase() in ENGLISH_TITLE_WORDS
    }

    fun isDeptToken(token: String): Boolean {
        val t = stripPunct(token)
        if (t.length < 2 || isTitleToken(t)) return false
        if (DEPT_SUFFIXES_STRONG.any { t.endsWith(it) && t.length > it.length }) return true
        if (DEPT_SUFFIXES_WEAK.any { t.endsWith(it) } && t.length >= 3) {
            if (t.length >= 4) return true
            if (DEPT_WORD_PREFIXES.any { t.startsWith(it) }) return true
            return t[0] !in COMMON_SURNAMES
        }
        return false
    }

    /** "홍길동"처럼 이름 모양인지 (성씨로 시작하는 한글 2~4자, 부서 단어 아님) */
    fun looksLikeKoreanName(t: String): Boolean {
        if (!isAllHangul(t) || t.length !in 2..4) return false
        if (t in NAME_STOPWORDS || DEPT_WORD_PREFIXES.any { t.startsWith(it) }) return false
        if (t.length >= 3 && COMPOUND_SURNAMES.any { t.startsWith(it) }) return true
        return t[0] in COMMON_SURNAMES
    }

    /** 한글 이름 후보의 기본 점수 (낮으면 이름 아님) */
    fun koreanNameScore(n: String): Int {
        if (!isAllHangul(n)) return -100
        var s = when (n.length) {
            3 -> 3
            2 -> 2
            4 -> 1
            else -> return -100
        }
        s += when {
            n.length >= 3 && COMPOUND_SURNAMES.any { n.startsWith(it) } -> 3
            n[0] in COMMON_SURNAMES -> 3
            n[0] in RARE_SURNAMES -> 1
            else -> 0
        }
        if (n in NAME_STOPWORDS || n in KOREAN_TITLES) s -= 20
        if (COMPANY_NAME_SUFFIXES.any { n.endsWith(it) && n.length > it.length }) s -= 20
        if (DEPT_WORD_PREFIXES.any { n.startsWith(it) }) s -= 20
        return s
    }
}
