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
        "반장", "조장", "직장", "기사", "기장", "기술사", "공학박사", "영업대표", "지배인", "점주",
    )

    /** 직함 앞에 붙는 말("관리" + "부장", "현장" + "소장", "영업" + "이사"). 여러 개가 이어질 수 있어요. */
    private val TITLE_PREFIXES: List<String> = listOf(
        "기술", "영업", "관리", "총괄", "생산", "품질", "업무", "건축", "현장", "공사", "공무", "구매", "기획", "개발", "설계",
        "시공", "안전", "총무", "경리", "재무", "지원", "사업", "해외", "국내", "마케팅", "검사", "경영", "상임", "수석", "선임",
        "책임", "영남", "호남", "부",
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

    /** 회사 이름을 고를 때만 보는 업종 끝말(v1.2). 사람 이름 끝에도 쓰는 말은 넣지 않아요. */
    val BUSINESS_SUFFIXES: List<String> = COMPANY_NAME_SUFFIXES + (
        // 기계·금속·전기
        "전기 전력 기전 전열 계전 전장 중전기 일렉트릭 일렉트로닉스 반도체 디스플레이 기계 기공 정공 정밀 공업 공업사 중공업 중기 " +
            "정밀공업 인더스트리 엔지니어링 이엔지 이엔씨 이앤씨 이앤지 테크놀로지 텍 테크윈 하이텍 파워텍 에너텍 메카트로닉스 " +
            "오토메이션 로보틱스 로봇 콘트롤 컨트롤 시스템즈 설비 공조 냉동 냉난방 에어컨 보일러 유압 펌프 모터 밸브 베어링 " +
            "볼트 공구 크레인 호이스트 지게차 중장비 특장 금속 메탈 스틸 철강 강재 강관 제강 특수강 스텐레스 스테인리스 단조 주조 " +
            "금형 몰드 도금 열처리 용접 용접기 파이프 와이어 케이블 " +
            // 건설·자재
            "종합건설 건업 토건 개발 주택 건재 자재 목재 유리 창호 샷시 철물 인테리어 조경 도장 페인트 방수 소방 방재 소방설비 " +
            "건축사사무소 설계사무소 제작소 구조 측량 " +
            // 화학·소재·환경·에너지
            "케미칼 케미컬 플라스틱 합성수지 고무 세라믹 소재 머티리얼즈 환경 환경기술 환경산업 에코 자원 에너지 솔라 태양광 " +
            "도시가스 가스 석유 정유 주유소 바이오 제지 섬유 텍스타일 어패럴 패션 " +
            // 정보·통신·방송·광고
            "정보통신 정보기술 정보시스템 소프트웨어 네트워크 네트웍 텔레콤 데이터 게임즈 콘텐츠 커뮤니케이션 커뮤니케이션즈 " +
            "광고 광고사 기획사 인쇄 인쇄사 출판사 신문사 방송 엔터테인먼트 사진관 " +
            // 유통·물류·교통
            "인터내셔널 인터내셔날 글로벌 트레이딩 코퍼레이션 홀딩스 그룹 상회 상점 백화점 마트 슈퍼 총판 직판장 물류 로지스 " +
            "로지스틱스 익스프레스 택배 통운 운수 운송 해운 항공 관광 여행사 투어 자동차 모터스 오토 카센터 정비 공업사 타이어 " +
            "렌탈 렌트카 조선소 " +
            // 금융·전문직·교육·의료
            "캐피탈 자산운용 투자증권 손해보험 생명보험 손해사정 파트너스 벤처스 컨설팅 법률사무소 세무회계 회계사무소 인증원 포장이사 " +
            "부동산 공인중개사 중개사무소 연구원 연구소 사무소 센터 지원센터 진흥원 학원 유치원 어린이집 교회 성당 " +
            "한의원 치과 안과 피부과 의료기 메디칼 메디컬 메디텍 " +
            // 음식·생활
            "식당 식품 수산 축산 농산 농장 농원 영농조합법인 정육점 갈비 횟집 국밥 칼국수 냉면 김밥 치킨 피자 떡집 베이커리 제과 " +
            "카페 커피 호텔 모텔 리조트 펜션 웨딩 상조 꽃집 화원 가구 헤어 헤어샵 미용실 뷰티 스포츠 골프 " +
            "시큐리티 경비 크린 클린 위생 방역 인력 아웃소싱 포장 패키지 팩토리 하우스"
        ).split(' ')

    /** 두 글자로 자주 쓰는 낱말. 성씨로 시작해서 외자 이름("전" + "기")으로 보이기 쉬워요. */
    val COMMON_NOUNS: Set<String> = (
        "전기 전자 전력 전산 전문 전국 전화 전시 기계 기술 기획 기업 안전 안내 정보 정밀 정비 정책 공사 공장 공업 공무 공구 공조 " +
            "인사 인증 인쇄 조경 조명 조립 조선 도시 도장 도로 도매 소방 소재 소매 방수 방재 배관 배송 용접 설비 설계 설치 건축 " +
            "건설 토목 통신 유통 유압 주방 주문 주식 주택 장비 장치 차량 자재 자동 현장 심사 고객 고무 연구 연마 금속 금융 금형 " +
            "강재 강관 구매 구조 구축 국내 국제 남부 동부 서부 북부 중부 노무 노동 문화 문구 민원 변압 보안 보험 부품 사업 사무 " +
            "상담 상품 상사 석유 석재 선박 선물 성형 세무 세차 손해 수리 수입 수출 시공 시설 식품 신용 안경 양식 여행 영업 영상 " +
            "예약 오일 온수 우리 우수 우편 운송 운영 원단 위생 은행 의료 의류 이동 임대 재료 재무 제작 제조 제품 제일 종합 지사 " +
            "지역 지원 지점 직영 진공 창호 채용 천막 철강 철거 철물 청소 체육 총무 축산 출판 판금 판매 포장 표면 품질 학원 해외 " +
            "홍보 화물 화학 환경 회계 한국 본사 업체 업종 종목 품목 대한"
        ).split(' ').toSet()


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
        return isKoreanTitle(t) || t.lowercase() in ENGLISH_TITLE_WORDS
    }

    /** 사전에 있는 직함이거나, 그 앞에 [TITLE_PREFIXES]가 붙은 말 */
    private fun isKoreanTitle(t: String): Boolean = t in KOREAN_TITLES ||
        TITLE_PREFIXES.any { t.length > it.length + 1 && t.startsWith(it) && isKoreanTitle(t.substring(it.length)) }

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
