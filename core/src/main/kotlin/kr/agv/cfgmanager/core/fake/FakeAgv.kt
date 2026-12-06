package kr.agv.cfgmanager.core.fake

import kr.agv.cfgmanager.core.agv.AgvFrame
import kr.agv.cfgmanager.core.agv.JoyState
import kr.agv.cfgmanager.core.agv.JoySub
import kr.agv.cfgmanager.core.agv.MgmtCodec
import kr.agv.cfgmanager.core.agv.MgmtFrame
import kr.agv.cfgmanager.core.agv.MgmtRequest
import kotlin.math.abs
import kotlin.math.min

/**
 * 가짜 메인보드 (계획서 F2). 브리지 `agv` 통과 줄의 본문(STX · ETX 제외)을 받아 `J` · `M` 응답 본문을 돌려준다.
 * 응답 없음(null)은 브리지가 `E timeout` 으로 바꾼다. 시간은 [clock](ms) 만 쓰고, 호출 때마다 앞당겨 계산한다.
 *
 * 파라미터 표는 코어 `s_view[]` · `s_limit[]` · `s_menu[]` 사본 ([imageKind] 1 이면 TST 포함, 램프 91~93 은 LO 켜졌을 때만 묶음 4 에 나옴).
 * 주입 손잡이: [obstacleFront] [obstacleBack] [estop] [stopSwitch] [running] [errorCode] [agvSupported] [dropReply]
 * [activeStep] [stationQueue] [stopCm] [profileEmpty].
 */
class FakeAgv(private val clock: () -> Long, agvId: Int = 7) {

    var obstacleFront = false
    var obstacleBack = false
    var estop = false
    var stopSwitch = false

    /** 자동 주행 중 (시작 스위치로도 켜진다). */
    var running = false
    var sequenceActive = false

    /** `ST` 스텝: 시퀀스 중에만 나감 (코어 `seq_active_step`). */
    var activeStep = 0

    /** 스테이션 큐. `ST` 에는 첫 칸만, 비면 0. */
    var stationQueue: List<Int> = emptyList()

    /** 정지 중 남은 거리 (cm). */
    var stopCm = 0

    /** 프로파일 비어 있음 (`ST` 플래그 0x80). */
    var profileEmpty = false
    var errorCode = 0

    /** false 면 `J` · `M` 을 모르는 구버전: 응답 없음. */
    var agvSupported = true

    /** true 면 모든 요청에 응답 없음. */
    var dropReply = false

    /** 0 현장, 1 개발. */
    var imageKind = 1
    var extBoard = 0
    var guideStart = 8
    var guideEnd = 9
    var guideDev = 0
    var recentTags: List<Int> = listOf(0x0101, 0x0102, 0x0103, 0x0104)

    var agvId: Int = agvId
        private set
    var rebootCount = 0
        private set

    val speed10: Int get() = speed
    val isRemote: Boolean get() = remoteOn

    private val values = IntArray(PARAM_MAX + 1)
    private var last = clock()
    private var speed = 0

    private var remoteOn = false
    private var remoteL = 0
    private var remoteR = 0
    private var remoteFlags = 0
    private var lastJoyMs = 0L
    private var lastRxMs = 0L
    private var clearStart = -1L
    private var identifyUntil = 0L

    private class Force(val value: Int, val expireMs: Long)
    private val forced = mutableMapOf<Int, Force>()

    private var tuning = false
    private var tuneMenu = 1
    private var tuneRun = false
    /** 코어 `s_mg.tk`: `TA` 뒤 키 받음, [TUNE_LINK_MS] 무통신이면 풀림 (`TA` 다시 필요). */
    private var tuneKeys = false
    private var lastMgmtMs = 0L

    init { resetParams() }

    fun param(idx: Int): Int = values[idx]

    fun setParam(idx: Int, value: Int) { values[idx] = value }

    /** 램프 깜박임 중인가 (`J I` 뒤 10 s). */
    fun identifying(): Boolean = clock() < identifyUntil

    fun handle(body: String): String? {
        val now = clock()
        advance(now)
        if (!agvSupported || dropReply || body.isEmpty()) return null
        return when (body[0]) {
            'J' -> joy(body, now)
            'M' -> mgmt(body, now)
            else -> null
        }
    }

    // ---- 시간 ----

    private fun advance(now: Long) {
        val dt = (now - last).coerceAtLeast(0)
        val from = last
        last = now
        forced.entries.removeAll { it.value.expireMs <= now }
        if (remoteOn && (stopSwitch || now - lastRxMs > REMOTE_IDLE_MS)) exitRemote()
        if (remoteOn) {
            val deadAt = lastJoyMs + DEADMAN_MS
            if (now > deadAt) clearStart = -1
            val live = (deadAt - from).coerceIn(0, dt)
            ramp(live, eval(now).target)
            ramp(dt - live, 0)
        } else {
            ramp(dt, if (estop || stopSwitch || errorCode != 0 || !running) 0 else values[P_DRS] * 10)
        }
    }

    private fun ramp(ms: Long, target: Int) {
        if (ms <= 0) return
        speed = if (target >= speed) min(target, speed + (ms * RAMP_UP).toInt()) else maxOf(target, speed - (ms * RAMP_DOWN).toInt())
    }

    private fun exitRemote() {
        remoteOn = false
        remoteL = 0; remoteR = 0; remoteFlags = 0
        clearStart = -1
    }

    // ---- J ----

    private class Eval(val state: JoyState, val reason: Int, val target: Int)

    private fun eval(now: Long): Eval {
        if (estop || stopSwitch) return Eval(JoyState.SafeStop, 6, 0)
        if (errorCode != 0) return Eval(JoyState.SafeStop, 8, 0)
        val sum = remoteL + remoteR
        val front = obstacleFront && values[P_OBS] / 10 > 0
        val back = obstacleBack && values[P_OBS] % 10 > 0
        val rotating = remoteL.toLong() * remoteR < 0
        // 코어 remote.c: 상태 B 는 센서가 보이면 방향과 무관, 목표 0 은 진행 방향만 (제자리 회전은 앞·뒤 어느 쪽이든)
        val halts = if (rotating) front || back else (sum > 0 && front) || (sum < 0 && back)
        val base = (abs(remoteL) + abs(remoteR)) * values[P_JSP] * 10 / 200
        val clearing = remoteFlags and 1 != 0 && clearStart >= 0 && now - clearStart < CLEAR_MS
        return when {
            clearing -> Eval(JoyState.ObstacleClear, 0, base / 2) // 코어: 해제 중(rel > 0)이면 막힘과 무관하게 `O`
            front || back -> Eval(JoyState.Blocked, 0, if (halts) 0 else base)
            else -> Eval(JoyState.Run, 0, base)
        }
    }

    private fun joy(body: String, now: Long): String? {
        if (body.length != JOY_LEN || !AgvFrame.isPrintableAscii(body) || !AgvFrame.bccOk(body)) return null
        if (!AgvFrame.isMsgId(body[2]) || body.substring(3, 5).toIntOrNull() != agvId) return null
        if (body.substring(15, 17) != AgvFrame.hex(AgvFrame.crc8(body.substring(0, 15)), 2)) return null
        val sub = JoySub.of(body[5]) ?: return null
        val wheels = parseWheels(body, sub) ?: return null
        lastRxMs = now
        val id = body[2]
        when (sub) {
            JoySub.Identify -> identifyUntil = now + IDENTIFY_MS
            JoySub.Enter -> {
                val why = enterReason()
                if (why != 0) return joyReply(id, JoyState.NotRemote, why)
                if (!remoteOn) { remoteOn = true; remoteL = 0; remoteR = 0; remoteFlags = 0; clearStart = -1 }
                lastJoyMs = now
            }
            JoySub.Drive -> {
                if (!remoteOn) return joyReply(id, JoyState.NotRemote, 2)
                lastJoyMs = now
                remoteL = wheels.first; remoteR = wheels.second
                val b0 = wheels.third and 1
                if (b0 != 0 && remoteFlags and 1 == 0) clearStart = now
                if (b0 == 0) clearStart = -1
                remoteFlags = wheels.third
            }
            JoySub.Stop -> { remoteL = 0; remoteR = 0; clearStart = -1 }
            JoySub.Exit -> exitRemote()
        }
        if (!remoteOn) return joyReply(id, JoyState.NotRemote, 0)
        val e = eval(now)
        return joyReply(id, e.state, e.reason)
    }

    /** 0 = 진입 가능, 아니면 `J` 사유 (계획서 4.9절 진입 조건). */
    private fun enterReason(): Int = when {
        remoteOn -> 0
        values[P_CML] != 1 -> 5
        tuning || forced.isNotEmpty() -> 2
        estop || stopSwitch -> 6
        errorCode != 0 -> 8
        running || speed > 0 || sequenceActive -> 1
        else -> 0
    }

    /** (왼, 오른, 플래그). 부호 · 크기 · 플래그 규칙에 어긋나면 null (DSP 폐기 조건). */
    private fun parseWheels(body: String, sub: JoySub): Triple<Int, Int, Int>? {
        val f = body.substring(6, 15)
        if (sub != JoySub.Drive && sub != JoySub.Stop) return if (f.all { it == '0' }) Triple(0, 0, 0) else null
        fun wheel(at: Int): Int? {
            val sign = when (f[at]) { '+' -> 1; '-' -> -1; else -> return null }
            val mag = f.substring(at + 1, at + 4)
            if (mag.any { it !in '0'..'9' }) return null
            return mag.toInt().takeIf { it <= 100 }?.times(sign)
        }
        val flags = f[8].digitToIntOrNull(16) ?: return null
        if (flags and 0xC != 0) return null
        val l = wheel(0) ?: return null
        val r = wheel(4) ?: return null
        return Triple(l, r, flags)
    }

    private fun joyReply(id: Char, state: JoyState, reason: Int): String {
        val head = "J0$id${AgvFrame.agv2(agvId)}${state.code}$reason${speed.coerceAtMost(999).toString().padStart(3, '0')}" +
            "${guideStart.toString().padStart(2, '0')}${guideEnd.toString().padStart(2, '0')}" +
            "${if (guideDev < 0) '-' else '+'}${abs(guideDev).coerceAtMost(99).toString().padStart(2, '0')}"
        return head + AgvFrame.bcc(head)
    }

    // ---- M ----

    private fun mgmt(body: String, now: Long): String? {
        val f = MgmtCodec.decode(body) ?: return null
        if (f.agvId != agvId && !(f.agvId == AgvFrame.WILDCARD_AGV && f.cmd == "ID")) return null
        val p = f.payload
        if (now - lastMgmtMs > TUNE_LINK_MS) tuneKeys = false
        lastMgmtMs = now
        fun ng(reason: Int) = reply(f, "NG", listOf(f.cmd[0].code, f.cmd[1].code, reason))
        fun ok(payload: List<Int>) = reply(f, f.cmd[0] + f.cmd[1].lowercase(), payload)
        fun result(code: Int) = if (code == 0) ok(listOf(0)) else ng(code)
        val bad = ng(NG_ARG)
        return when (f.cmd) {
            "ID" -> if (p.isEmpty()) ok(id()) else bad
            "ST" -> if (p.isEmpty()) ok(status()) else bad
            "PG" -> if (p.size == 2 && p[0] in 1..5 && p[1] in 0..1) ok(group(p[0], p[1] == 1)) else bad
            "PI" -> if (p.size == 1) info(p[0])?.let { ok(it) } ?: bad else bad
            "PR" -> if (p.size == 2 && p[1] in 1..15) ok((0 until p[1]).flatMap { word(values.getOrElse(p[0] + it) { 0 }) }) else bad
            "PW" -> if (p.size == 3) write(p[0], ((p[1] shl 8) or p[2]).toShort().toInt(), f) else bad
            "IO" -> if (p.isEmpty()) ok(io()) else bad
            "OF" -> if (p.size == 3) result(force(p[0], p[1], p[2], now)) else bad
            "OC" -> if (p.size == 1 && (p[0] in 0..24 || p[0] == MgmtRequest.MELODY || p[0] == MgmtRequest.ALL)) {
                if (p[0] == MgmtRequest.ALL) forced.clear() else forced.remove(p[0])
                result(0)
            } else bad
            "SW" -> if (p.size == 1 && p[0] in 1..3) result(switch(p[0])) else bad
            "TA" -> if (p.isEmpty()) result(tuneEnter()) else bad
            "TK" -> if (p.size == 1) result(tuneKey(p[0])) else bad
            "TX" -> if (p.isEmpty()) { if (tuning) ok(tuneText()) else ng(NG_MODE) } else bad
            "RB" -> if (p.size == 1 && p[0] == 0xA5) result(reboot()) else bad
            else -> bad
        }
    }

    private fun reply(f: MgmtFrame, cmd: String, payload: List<Int>) = MgmtCodec.encode(agvId, f.msgId, cmd, payload)

    private fun word(v: Int) = listOf((v shr 8) and 0xFF, v and 0xFF)

    private fun u32(v: Long) = listOf(((v shr 24) and 0xFF).toInt(), ((v shr 16) and 0xFF).toInt(), ((v shr 8) and 0xFF).toInt(), (v and 0xFF).toInt())

    private fun bit(n: Int, on: Boolean): Long = if (on) 1L shl n else 0L

    private fun id(): List<Int> = listOf(0, 69, 0, 1, imageKind) + word(values[P_V]) + listOf(1, 32, agvId)

    private fun status(): List<Int> {
        val flags = (if (running || speed > 0) 1 else 0) or (if (speed > 0 && !running && !remoteOn) 2 else 0) or
            (if (sequenceActive) 4 else 0) or (if (estop) 8 else 0) or (if (obstacleFront) 0x10 else 0) or
            (if (obstacleBack) 0x20 else 0) or (if (stopSwitch) 0x40 else 0) or (if (profileEmpty) 0x80 else 0)
        val tags = (recentTags + List(4) { 0 }).take(4)
        val step = if (sequenceActive) activeStep.coerceIn(0, 255) else 0
        return listOf(modeNow(), flags, step) + word(speed) + listOf(values[P_DRS] and 0xFF) +
            word(errorCode) + word(0) + word(0) + word(stationQueue.firstOrNull() ?: 0) + word(0) + // 태그 수는 0 고정(출처 없음)
            word(values[P_VT]) + listOf(values[P_CR]) + word(stopCm) + tags.flatMap { word(it) }
    }

    /** 0 자동 · 3 원격 · 4 튜닝 · 5 IO 시험 (수동 모드는 흉내 내지 않음). */
    private fun modeNow(): Int = when {
        tuning -> 4
        remoteOn -> 3
        forced.isNotEmpty() -> 5
        else -> 0
    }

    private fun group(g: Int, hidden: Boolean): List<Int> {
        val list = menu(g).filter { hidden || it !in HIDDEN }
        return listOf(list.size) + list
    }

    private fun menu(g: Int): List<Int> = when (g) {
        4 -> listOf(36, 41, 33, 37, 31, 5, 45, 40, 6, 9, 10, 27) + (if (values[P_LO] != 0) LAMPS else emptyList())
        1 -> (if (imageKind == 1) listOf(P_TST) else emptyList()) + listOf(1, 2, 3, 54, 55, 12, 13, 11, 56, 57, 28)
        2 -> listOf(19, 35, 14, 8, 7, 32, 58, 50, 17, 34, 53, 44, 60)
        3 -> listOf(25, 22, 24, 23, 26, 20, 21, 52)
        else -> listOf(48, 49, 47, 46, 4, 43, 39)
    }

    private fun spec(idx: Int): Spec? = SPECS[idx]?.takeIf { idx != P_TST || imageKind == 1 }

    private fun info(idx: Int): List<Int>? {
        val s = spec(idx) ?: return null
        val flags = (if (s.readOnly) 1 else 0) or (if (s.up > 10000) 2 else 0)
        return s.name.map { it.code } + listOf(s.digits) + word(s.low) + word(s.up) + word(s.def) + word(values[idx]) + listOf(flags)
    }

    /** `PW`: 연결 → 상태(FT-33) → 한계 순. */
    private fun write(idx: Int, value: Int, f: MgmtFrame): String {
        fun ng(reason: Int) = reply(f, "NG", listOf('P'.code, 'W'.code, reason))
        idleNg().let { if (it != 0) return ng(it) }
        val s = spec(idx)?.takeIf { !it.readOnly } ?: return ng(NG_ARG)
        if (!s.accepts(value)) return ng(NG_LIMIT)
        var stored = value
        if (idx == P_INT) {
            // 코어: 77 = 기본값 + 통신 CML 0 · ID_ 0 → 이후 호기 불일치 (복구 = FND 로 CML · ID_ 재설정)
            if (value == 77) { resetParams(); values[P_CML] = 0; values[P_ID] = 0; agvId = 0 }
            stored = 0
        }
        values[idx] = stored
        if (idx == P_ID) agvId = stored
        return reply(f, "Pw", listOf(0) + word(stored))
    }

    private fun io(): List<Int> {
        val inputs = bit(17, stopSwitch) or bit(18, estop) or bit(21, obstacleFront) or bit(22, obstacleBack)
        var outputs = bit(16, !(estop || stopSwitch || errorCode != 0)) or bit(17, errorCode != 0 || estop) or bit(18, remoteOn)
        var mask = 0L
        for ((id, force) in forced) {
            if (id == MgmtRequest.MELODY) { mask = mask or MELODY_BIT; continue }
            mask = mask or (1L shl id)
            outputs = if (force.value != 0) outputs or (1L shl id) else outputs and (1L shl id).inv()
        }
        val melody = forced[MgmtRequest.MELODY]?.value ?: 0
        return u32(inputs) + listOf(0) + u32(outputs) + listOf(melody and 0xFF) + u32(mask) + listOf(extBoard)
    }

    /** 정지 · 대기 (코어 `idle_ng`): 0 = 허용, 아니면 거부 사유. */
    private fun idleNg(): Int = when {
        values[P_CML] != 1 -> NG_LINK
        tuning || remoteOn -> NG_MODE
        estop || stopSwitch || errorCode != 0 -> NG_SAFETY
        running || speed > 0 -> NG_RUNNING
        else -> 0
    }

    /**
     * `OF`: 0 또는 거부 사유 (FT-39). 인자 검사가 먼저 (값 0~1 · 유지 1~100 · 핀 있는 출력만: 확장 0~15 는 확장 보드 있을 때,
     * 앰프 · BRAKE 23~24 · 25 이상 없음, 멜로디 0x40), 그다음 정지 · 대기.
     */
    private fun force(output: Int, value: Int, hold: Int, now: Long): Int = when {
        value > 1 || hold !in 1..100 || (output > OUT_LAST && output != MgmtRequest.MELODY) ||
            (output <= 15 && extBoard == 0) -> NG_ARG
        else -> idleNg().also {
            if (it == 0) forced[output] = Force(value, now + hold * 100L)
        }
    }

    private fun switch(which: Int): Int = when (which) {
        MgmtRequest.STOP -> { running = false; exitRemote(); 0 }
        MgmtRequest.START -> when {
            values[P_CML] != 1 -> NG_LINK
            running || speed > 0 -> NG_RUNNING
            remoteOn || tuning || forced.isNotEmpty() -> NG_MODE
            estop || stopSwitch -> NG_SAFETY
            errorCode != 0 -> NG_OTHER
            else -> { running = true; 0 }
        }
        else -> when {
            running || remoteOn || speed > 0 -> NG_RUNNING
            estop || stopSwitch -> NG_SAFETY
            else -> { errorCode = 0; 0 }
        }
    }

    private fun tuneEnter(): Int = when {
        values[P_CML] != 1 -> NG_LINK
        tuning -> { tuneKeys = true; 0 } // 코어 `do_ta`: 튜닝 중이면 다시 켜지 않고 키 입력만
        running || remoteOn || speed > 0 -> NG_RUNNING
        forced.isNotEmpty() -> NG_MODE
        else -> { tuning = true; tuneKeys = true; tuneMenu = 1; tuneRun = false; 0 }
    }

    private fun tuneKey(key: Int): Int {
        if (!tuning || !tuneKeys) return NG_MODE
        if (key == MgmtRequest.TUNE_KEY_START) tuneRun = !tuneRun else tuneMenu = if (tuneMenu == 1) 2 else 1
        return 0
    }

    /** 글자는 대문자, 점 · 깜박임 비트 b0 = 첫 글자 ~ b4 = 끝 글자 (코어 `TX`). 메뉴 = `tune_menu` (T1 = 1000, T2 = 2000). */
    private fun tuneText(): List<Int> = "T$tuneMenu   ".map { it.code } + listOf(0, 0, if (tuneRun) 1 else 0) + word(tuneMenu * 1000)

    private fun reboot(): Int {
        if (values[P_CML] != 1) return NG_LINK
        if (running || remoteOn || speed > 0) return NG_RUNNING
        errorCode = 0; tuning = false; tuneRun = false; forced.clear()
        rebootCount++
        return 0
    }

    /** 전 항목 기본값 (호기 · 통신 방식 · 읽기 전용 값은 유지/고정). */
    private fun resetParams() {
        for ((i, s) in SPECS) values[i] = s.def
        values[P_ID] = agvId
        values[P_CML] = 1
        values[P_VT] = 482; values[P_CR] = 85; values[P_V] = 143
    }

    private class Spec(val name: String, val digits: Int, val low: Int, val up: Int, val def: Int = 0, val readOnly: Boolean = false) {
        /** [up] 이 10000 을 넘으면 자리별 한계: 두 자리 모두 `up - 10000` 의 일의 자리 이하. */
        fun accepts(v: Int): Boolean {
            if (up <= 10000) return v in low..up
            val max = (up - 10000) % 10
            return v in 0..99 && v / 10 <= max && v % 10 <= max
        }
    }

    companion object {
        const val DEADMAN_MS = 300L
        const val CLEAR_MS = 30_000L
        const val REMOTE_IDLE_MS = 30_000L

        /** 코어 `mgmt_poll` 링크 끊김 (튜닝 키 풀림). */
        const val TUNE_LINK_MS = 2_000L
        private const val IDENTIFY_MS = 10_000L
        private const val OUT_LAST = 22 // OUT_BUZZER: 핀 있는 마지막 출력
        private const val MELODY_BIT = 1L shl 31
        private const val JOY_LEN = 18
        private const val RAMP_UP = 0.5
        private const val RAMP_DOWN = 1.0

        private const val NG_RUNNING = 1
        private const val NG_MODE = 2
        private const val NG_LIMIT = 4
        private const val NG_LINK = 5
        private const val NG_SAFETY = 6
        private const val NG_ARG = 7
        private const val NG_OTHER = 9

        const val P_DRS = 1
        const val P_OBS = 8
        const val P_JSP = 11
        const val P_ID = 25
        const val P_CML = 31
        const val P_LO = 27
        const val P_INT = 46
        const val P_V = 47
        const val P_VT = 48
        const val P_CR = 49
        const val P_TST = 59
        private const val PARAM_MAX = 93
        private val LAMPS = listOf(91, 92, 93)

        /** 숨김 3개 (`s_menu[]` 뒤쪽): ATD · SR · L. */
        private val HIDDEN = setOf(4, 43, 39)

        private val SPECS: Map<Int, Spec> = buildMap {
            fun s(i: Int, n: String, d: Int, lo: Int, up: Int, def: Int = 0) { put(i, Spec(n, d, lo, up, def)) }
            s(1, "DRS", 2, 7, 60, 30); s(2, "LOS", 2, 3, 60, 25); s(3, "TNS", 2, 3, 25, 13); s(4, "ATD", 1, 0, 3)
            s(5, "ITM", 2, 0, 99); s(6, "SND", 0, 0, 1, 1); s(7, "BPS", 2, 10000, 10055, 11); s(8, "OBS", 2, 10000, 10022, 11)
            s(9, "DSM", 2, 1, 10, 10); s(10, "BO-", 2, -9, 9); s(11, "JSP", 2, 7, 60, 50); s(12, "ACC", 2, 5, 60, 8)
            s(13, "DCC", 2, 20, 60, 40); s(14, "AS ", 3, 0, 999); s(15, "ST ", 3, 0, 99); s(16, "BRM", 1, 0, 9)
            s(17, "TFB", 2, 10000, 10022, 22); s(18, "TAG", 1, 5, 9, 5); s(19, "SL ", 3, 0, 300, 35); s(20, "K_P", 2, 0, 99)
            s(21, "K_I", 2, 0, 20); s(22, "WS ", 3, 10, 500, 202); s(23, "RG ", 3, 1, 250, 40); s(24, "WW ", 3, 30, 300, 60)
            s(25, "ID_", 2, 0, 99); s(26, "AT ", 3, 0, 999); s(27, "LO ", 3, 0, 1); s(28, "SPN", 2, 0, 999)
            s(29, "SSN", 2, 1, 99, 1); s(30, "TTY", 1, 0, 99); s(31, "CML", 2, 0, 1); s(32, "FL ", 3, 0, 900)
            s(33, "ASS", 2, 10000, 10066); s(34, "BGO", 2, 1, 99); s(35, "CD ", 3, 0, 999, 54); s(36, "WRT", 2, 0, 99, 60)
            s(37, "CT ", 3, 0, 989, 5); s(38, "GSR", 2, 0, 2); s(39, "L  ", 4, 0, 4095); s(40, "EST", 2, 0, 99)
            s(41, "RCI", 2, 0, 99); s(42, "LUS", 2, 0, 10011); s(43, "SR ", 3, -999, 999); s(44, "GTO", 2, 0, 99)
            s(45, "AV-", 2, 0, 99, 11); s(46, "INT", 2, 0, 99)
            for ((i, n) in listOf(47 to "V_ ", 48 to "VT ", 49 to "CR ")) put(i, Spec(n, 3, 0, 0, readOnly = true))
            s(50, "GD ", 3, 100, 999, 250); s(51, "OPT", 2, 0, 63); s(52, "FF ", 3, 0, 999); s(53, "ES ", 2, 0, 99)
            s(54, "EDS", 2, 0, 60); s(55, "ETN", 2, 0, 25); s(56, "EAC", 2, 0, 60); s(57, "EDC", 2, 0, 60)
            s(58, "LDS", 0, 0, 1); s(59, "TST", 2, 0, 12); s(60, "AD ", 3, 0, 999)
            for ((i, n) in LAMPS.zip(listOf("G  ", "R  ", "Y  "))) s(i, n, 2, 0, 36)  // 램프 확장: 이름 첫 글자만
        }
    }
}
