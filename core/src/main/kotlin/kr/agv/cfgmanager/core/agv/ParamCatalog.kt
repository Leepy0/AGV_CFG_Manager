package kr.agv.cfgmanager.core.agv

/** 파라미터 편집기 종류 (계획서 4.10절). 자릿수 0 은 켬/끔, 읽기 전용은 VT · CR · V_. */
enum class ParamEditor { Number, Digits, Toggle, ReadOnly }

/**
 * FND 이름 한 항목의 앱 쪽 정보. [danger] = 저장 전 확인 팝업 대상 (FT-34),
 * [dangerValue] 가 있으면 그 값일 때만 위험 (INT 77).
 * [maxDigit] 는 [ParamEditor.Digits] 에서 자리별 상한.
 */
data class ParamSpec(
    val name: String,
    val label: String,
    val unit: String? = null,
    val editor: ParamEditor = ParamEditor.Number,
    val danger: Boolean = false,
    val dangerValue: Int? = null,
    val maxDigit: Int = 0,
) {
    /** [newValue] 저장 전 확인 팝업이 필요한가. */
    fun needsConfirm(newValue: Int): Boolean = danger && (dangerValue == null || dangerValue == newValue)
}

/**
 * FND 이름(3글자, 뒤 공백 제외) → 한글 이름 · 단위 · 편집기 · 위험 여부.
 * 이름 · 자릿수 · 한계 · 기본값은 펌웨어(`PI`)가 준다. 여기는 표시용 보충만 가진다.
 * 단위는 펌웨어 헤더에서 확인한 것만 적는다.
 */
object ParamCatalog {
    private val specs: Map<String, ParamSpec> = listOf(
        ParamSpec("DRS", "최고속도", "m/min"),
        ParamSpec("LOS", "저속", "m/min"),
        ParamSpec("TNS", "회전속도", "m/min"),
        ParamSpec("ATD", "자동 주행 모드"),
        ParamSpec("ITM", "인터페이스 모드", danger = true),
        ParamSpec("SND", "소리", editor = ParamEditor.Toggle),
        ParamSpec("BPS", "범퍼", editor = ParamEditor.Digits, maxDigit = DigitParam.BPS_MAX_DIGIT),
        ParamSpec("OBS", "장애물", editor = ParamEditor.Digits, maxDigit = DigitParam.OBS_MAX_DIGIT),
        ParamSpec("DSM", "표시 모드"),
        ParamSpec("BO-", "배터리 보정", "0.1V"),
        ParamSpec("JSP", "조종속도", "m/min"),
        ParamSpec("ACC", "가속"),
        ParamSpec("DCC", "감속"),
        ParamSpec("AS", "자동출발", "초"),
        ParamSpec("ST", "스테이션"),
        ParamSpec("TFB", "전후진 모드"),
        ParamSpec("SL", "정지거리", "cm"),
        ParamSpec("K_P", "조향 P"),
        ParamSpec("K_I", "조향 I"),
        ParamSpec("WS", "바퀴 지름", "mm", danger = true),
        ParamSpec("RG", "감속비", danger = true),
        ParamSpec("WW", "바퀴 간격", "mm", danger = true),
        ParamSpec("ID_", "호기번호", danger = true),
        ParamSpec("AT", "차량 종류", danger = true),
        ParamSpec("LO", "램프 확장"),
        ParamSpec("SPN", "최저속도", "m/min"),
        ParamSpec("CML", "통신 방식", danger = true),
        ParamSpec("FL", "전진 정지거리", "cm"),
        ParamSpec("ASS", "ACS 대기"),
        ParamSpec("BGO", "분기 오프셋"),
        ParamSpec("CD", "교차 진입", "cm"),
        ParamSpec("WRT", "ACS 통신"),
        ParamSpec("CT", "ACS 재시도", "초"),
        ParamSpec("L", "호환 비트"),
        ParamSpec("EST", "오류 보고", "분"),
        ParamSpec("RCI", "교차 재시도", "0.1초"),
        ParamSpec("SR", "조향 보정"),
        ParamSpec("GTO", "가이드 시간초과"),
        ParamSpec("AV-", "ACS 버전"),
        ParamSpec("INT", "초기화", danger = true, dangerValue = 77),
        ParamSpec("V_", "버전", editor = ParamEditor.ReadOnly),
        ParamSpec("VT", "배터리", "0.1V", ParamEditor.ReadOnly),
        ParamSpec("CR", "배터리", "%", ParamEditor.ReadOnly),
        ParamSpec("GD", "가이드 거리", "mm"),
        ParamSpec("FF", "피드포워드"),
        ParamSpec("ES", "엔코더 고착", "10ms"),
        ParamSpec("EDS", "공차 속도", "m/min"),
        ParamSpec("ETN", "공차 회전", "m/min"),
        ParamSpec("EAC", "공차 가속"),
        ParamSpec("EDC", "공차 감속"),
        ParamSpec("LDS", "적재 감지", editor = ParamEditor.Toggle),
        ParamSpec("TST", "시험"),
        ParamSpec("AD", "액추에이터 지연", "0.1초"),
    ).associateBy { it.name }

    /** 개발자 옵션에서만 보이는 항목 (FT-35). `TST` 포함. */
    val developerOnly: Set<String> = setOf("ATD", "SR", "L", "TST")

    /** [fndName] 은 `PI` 응답 이름 (뒤 공백 허용). 표에 없으면 null. */
    fun of(fndName: String): ParamSpec? = specs[fndName.trim()]

    /** 표에 없는 이름은 FND 이름 그대로 보여 준다. */
    fun label(fndName: String): String = of(fndName)?.label ?: fndName.trim()

    /** 펌웨어 자릿수 0 은 켬/끔, `PI` 읽기 전용 플래그가 서면 읽기 전용이 표 값보다 우선. */
    fun editor(fndName: String, digits: Int, readOnly: Boolean): ParamEditor = when {
        readOnly -> ParamEditor.ReadOnly
        digits == 0 -> ParamEditor.Toggle
        else -> of(fndName)?.editor?.takeIf { it != ParamEditor.Toggle } ?: ParamEditor.Number
    }

    fun needsConfirm(fndName: String, newValue: Int): Boolean = of(fndName)?.needsConfirm(newValue) ?: false
}
