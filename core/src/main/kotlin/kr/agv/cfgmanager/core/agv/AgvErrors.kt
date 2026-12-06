package kr.agv.cfgmanager.core.agv

/** 메인보드 오류 코드와 거부 사유 문구 (단어만, FT-20). 코드는 `drive.h ERR_*`, 사유는 `mgmt.h MGMT_NG_*`. */
object AgvErrors {
    private val errors = mapOf(
        200 to "앰프 과부하 L",
        201 to "앰프 과부하 R",
        202 to "엔코더 고착 L",
        203 to "엔코더 고착 R",
        204 to "비상정지",
        205 to "범퍼",
        250 to "파라미터 한계",
        251 to "파라미터 체크섬",
        255 to "가이드 통신",
        257 to "가이드 범위",
        258 to "가이드 센서",
        260 to "배터리 과전압",
        265 to "분기 시간초과",
        270 to "센서 정지 실패",
        277 to "정지 접근",
        280 to "배터리 부족",
        281 to "장애물",
        285 to "교차 대기",
        286 to "교차 무응답",
        290 to "일시정지",
    )

    /** 0 = 오류 없음. 표에 없는 코드는 번호만. */
    fun errorName(code: Int): String = if (code == 0) "정상" else errors[code] ?: "오류 $code"

    /** 화면 표시용: `오류 257` 형태 (4.10절 문구). */
    fun errorLabel(code: Int): String = "오류 $code"

    /**
     * 링크 실패 단어 (화면 공용 표). [LinkFailure.Busy] 는 브리지 `E busy`(굽기 · 스테이징)와
     * 앱의 긴 작업(적용 · 원본 받기) 둘 다라 `작업 중`.
     */
    fun linkFailure(f: LinkFailure): String = when (f) {
        LinkFailure.Unsupported -> "미지원"
        LinkFailure.DspTimeout -> "응답 없음"
        LinkFailure.Busy -> "작업 중"
        is LinkFailure.Rejected -> "거부"
        is LinkFailure.Channel -> "연결 끊김"
        is LinkFailure.BadReply -> "응답 오류"
    }

    /** `NG` 응답 사유 (`MGMT_NG_*`). */
    fun ngReason(reason: Int): String = when (reason) {
        1 -> "주행 중"
        2 -> "모드"
        3 -> "토큰"
        4 -> "한계"
        5 -> "링크"
        6 -> "안전 입력"
        7 -> "값 오류"
        9 -> "기타"
        else -> "사유 $reason"
    }

    /** `J` 응답 사유 자리 (계획서 4.5절): NG 사유와 같은 번호, 8 = 오류 코드 있음. */
    fun joyReason(reason: Int): String = when (reason) {
        0 -> ""
        1 -> "주행 중"
        2 -> "모드"
        5 -> "링크"
        6 -> "안전 입력"
        7 -> "값 오류"
        8 -> "오류 있음"
        9 -> "기타"
        else -> "사유 $reason"
    }
}
