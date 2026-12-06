package kr.agv.cfgmanager.ui.param

import kr.agv.cfgmanager.core.agv.DigitParam
import kr.agv.cfgmanager.core.agv.LinkFailure
import kr.agv.cfgmanager.core.agv.LinkResult
import kr.agv.cfgmanager.core.agv.MgmtReply
import kr.agv.cfgmanager.core.agv.MgmtRequest
import kr.agv.cfgmanager.core.agv.ParamCatalog
import kr.agv.cfgmanager.core.agv.ParamEditor

/** 묶음 탭 5개 (FND 메뉴 순서, `PG` 묶음 1~5). */
val PARAM_GROUPS: List<String> = listOf("속도", "주행", "차량", "통신", "정보")

/** `PI` 가 주는 항목 고정 정보 (값 제외). 브리지 주소 + 코어 버전 키로 메모리에 둔다. */
data class ParamStatic(
    val name: String, val digits: Int, val min: Int, val max: Int, val default: Int, val flags: Int,
)

/** 목록 한 줄. 이름 · 한계 · 기본값은 펌웨어(`PI`), 한글 이름 · 단위 · 위험 표시는 앱 `ParamCatalog`. */
data class ParamItem(val index: Int, val info: ParamStatic, val value: Int) {
    val name: String get() = info.name
    val label: String get() = ParamCatalog.label(info.name)
    val unit: String? get() = ParamCatalog.of(info.name)?.unit
    val readOnly: Boolean get() = info.flags and 1 != 0
    val editor: ParamEditor get() = ParamCatalog.editor(info.name, info.digits, readOnly)
    /** 자리별 상한: `PI` 자리별 한계 플래그면 상한(10000 + 자리 상한)에서, 아니면 앱 표에서. */
    val maxDigit: Int get() =
        if (info.flags and 2 != 0 && info.max > 10000) (info.max - 10000) % 10 else ParamCatalog.of(info.name)?.maxDigit ?: 0
    val danger: Boolean get() = ParamCatalog.of(info.name)?.danger == true

    /** 기본값과 다름 (줄 앞 점). */
    val changed: Boolean get() = value != info.default

    /** 한계 안인가. 자리별 편집기는 자리마다 [maxDigit] 이하. */
    fun accepts(v: Int): Boolean = when (editor) {
        ParamEditor.Digits -> DigitParam.of(v, maxDigit) != null
        ParamEditor.Toggle -> v == 0 || v == 1
        ParamEditor.ReadOnly -> false
        ParamEditor.Number -> v in info.min..info.max
    }

    fun needsConfirm(v: Int): Boolean = ParamCatalog.needsConfirm(name, v)

    fun show(v: Int = value): String = if (editor == ParamEditor.Toggle) (if (v == 0) "끔" else "켬") else v.toString()
}

/** 읽기 · 쓰기 실패 문구 (단어만). */
enum class ParamFail(val text: String) {
    Limit("한계 밖"),
    Running("주행 중"),
    Mode("모드"),
    NoReply("응답 없음"),
    Unsupported("미지원"),
    Busy("작업 중"),
    NotConnected("연결 없음"),
    Link("링크"),

    /** `INT` 77 뒤: 통신 · 호기 초기화로 브리지와 연결 끊김. */
    Reset("초기화 · 연결 끊김"),
}

/** `mgmt.h MGMT_NG_*`: 1 운전 중 · 2 모드 · 4 한계. 그 밖은 응답 없음으로 묶는다. */
fun ngFail(reason: Int): ParamFail = when (reason) {
    1 -> ParamFail.Running
    2 -> ParamFail.Mode
    4 -> ParamFail.Limit
    5 -> ParamFail.Link
    else -> ParamFail.NoReply
}

fun LinkFailure.toFail(): ParamFail = when (this) {
    LinkFailure.Unsupported -> ParamFail.Unsupported
    LinkFailure.Busy -> ParamFail.Busy
    is LinkFailure.Channel -> ParamFail.NotConnected
    else -> ParamFail.NoReply
}

/** FT-33: 정지 · 대기만 쓴다 (주행 · 정지 중 · 시퀀스 아님, 모드 자동 · 수동). null = 쓸 수 있음. */
fun writeBlock(st: MgmtReply.Status): ParamFail? = when {
    st.flags and 0x07 != 0 -> ParamFail.Running
    st.mode > 1 -> ParamFail.Mode
    else -> null
}

/** 자리별 편집기 선택지 이름 (FT-12): OBS 미사용 · 사용 · 자동출발, BPS 미사용 · 사용 · 2초~5초. */
fun digitLabels(name: String, maxDigit: Int): List<String> = when (name) {
    "BPS" -> listOf("미사용", "사용") + (2..maxDigit).map { "${it}초" }
    else -> listOf("미사용", "사용", "자동출발").take(maxDigit + 1)
}

sealed interface ParamLoad {
    data class Ok(val items: List<ParamItem>, val coreVersion: String) : ParamLoad
    data class Fail(val why: ParamFail) : ParamLoad
}

sealed interface ParamWrite {
    data class Saved(val value: Int) : ParamWrite
    data class Failed(val why: ParamFail) : ParamWrite
}

typealias MgmtCall = suspend (MgmtRequest) -> LinkResult<MgmtReply>

/**
 * 읽기 · 쓰기 흐름 (계획서 F4). [call] 은 `AgvLink.mgmt` 한 번. 호출은 한 번에 하나씩 순서대로 한다.
 * [caches] = (주소 + 코어 버전 + 이미지 종류) → 항목 번호 → 고정 정보. `PI` 는 처음 한 번만 부른다.
 */
class ParamRepository(
    private val call: MgmtCall,
    private val caches: MutableMap<String, MutableMap<Int, ParamStatic>> = HashMap(),
    private val scope: String = "",
) {
    private var cache: MutableMap<Int, ParamStatic> = HashMap()

    private suspend inline fun <reified T : MgmtReply> ask(req: MgmtRequest): Pair<T?, ParamFail?> =
        when (val r = call(req)) {
            is LinkResult.Fail -> null to r.failure.toFail()
            is LinkResult.Ok -> when (val v = r.value) {
                is T -> v to null
                is MgmtReply.Ng -> null to ngFail(v.reason)
                else -> null to ParamFail.NoReply
            }
        }

    /** 묶음 [group](1~5) 읽기. [developer] 가 아니면 숨김 3개와 `TST` 를 뺀다 (FT-35). */
    suspend fun load(group: Int, developer: Boolean): ParamLoad {
        val (id, idFail) = ask<MgmtReply.Id>(MgmtRequest.Id)
        if (id == null) return ParamLoad.Fail(idFail!!)
        cache = caches.getOrPut("$scope|${id.coreVersion}|${id.imageKind}") { HashMap() }
        val (groups, gFail) = ask<MgmtReply.Groups>(MgmtRequest.Groups(group, developer))
        if (groups == null) return ParamLoad.Fail(gFail!!)
        val values = HashMap<Int, Int>()
        for (n in groups.numbers) {
            if (n in cache) continue
            val (pi, fail) = ask<MgmtReply.ParamInfo>(MgmtRequest.ParamInfo(n))
            if (pi == null) return ParamLoad.Fail(fail!!)
            cache[n] = ParamStatic(pi.name.trim(), pi.digits, pi.min, pi.max, pi.default, pi.flags)
            values[n] = pi.value
        }
        val stale = groups.numbers.filter { it !in values }
        for (window in windows(stale)) {
            val (pr, fail) = ask<MgmtReply.ParamValues>(MgmtRequest.ParamRead(window.first, window.last - window.first + 1))
            if (pr == null) return ParamLoad.Fail(fail!!)
            for (i in window) values[i] = pr.values.getOrElse(i - window.first) { 0 }
        }
        val items = groups.numbers.map { ParamItem(it, cache.getValue(it), values.getValue(it)) }
            .filter { developer || it.name !in ParamCatalog.developerOnly }
        return ParamLoad.Ok(items, id.coreVersion)
    }

    /** 번호 목록을 `PR` 한 번(≤ 15칸)에 닿는 구간으로 묶는다. */
    fun windows(indices: List<Int>): List<IntRange> {
        val sorted = indices.sorted()
        val out = mutableListOf<IntRange>()
        var i = 0
        while (i < sorted.size) {
            val start = sorted[i]
            var end = start
            while (i < sorted.size && sorted[i] - start < MAX_READ) { end = sorted[i]; i++ }
            out += start..end
        }
        return out
    }

    /** 항목 하나 `PW`. 응답의 저장된 값이 화면 값이다. */
    suspend fun write(item: ParamItem, value: Int): ParamWrite {
        if (!item.accepts(value)) return ParamWrite.Failed(ParamFail.Limit)
        val (w, fail) = ask<MgmtReply.ParamWritten>(MgmtRequest.ParamWrite(item.index, value))
        if (w == null) return ParamWrite.Failed(fail!!)
        return if (w.result == 0) ParamWrite.Saved(w.value) else ParamWrite.Failed(ngFail(w.result))
    }

    /** 쓰기 허용 상태 확인 (`ST`). null = 쓸 수 있음. */
    suspend fun block(): ParamFail? {
        val (st, fail) = ask<MgmtReply.Status>(MgmtRequest.Status)
        return if (st == null) fail else writeBlock(st)
    }

    private companion object { const val MAX_READ = 15 }
}

/** 전체 값 파일 (FT-36): 줄마다 `이름 값`. */
fun paramDump(agvId: Int, coreVersion: String, items: List<ParamItem>): String = buildString {
    appendLine("agv %02d core %s".format(agvId, coreVersion))
    items.forEach { appendLine("${it.name} ${it.value}") }
}
