package kr.agv.cfgmanager.ui.tune

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kr.agv.cfgmanager.core.agv.AgvErrors
import kr.agv.cfgmanager.core.agv.LinkFailure
import kr.agv.cfgmanager.core.agv.LinkResult
import kr.agv.cfgmanager.core.agv.MgmtReply
import kr.agv.cfgmanager.core.agv.MgmtRequest

/** 튜닝 `M` 명령 한 번 (실제 = 세션 잠금 + [kr.agv.cfgmanager.core.agv.AgvLink], 시험 = FakeAgv). */
fun interface TuneLink {
    suspend fun mgmt(req: MgmtRequest): LinkResult<MgmtReply>
}

/** 튜닝 키 값 (코어 `ui.h KEY_*`, START 는 계획서 4.6절 0x40). */
object TuneKeys {
    const val MODE = 0x01
    const val SHIFT = 0x02
    const val UP = 0x04
    const val RESET = 0x08
    const val SET = 0x10
    const val DOWN = 0x20
    const val START = MgmtRequest.TUNE_KEY_START
}

enum class TunePhase { Idle, Active, Ended }

/**
 * 화면 상태. [text] = FND 5글자(대문자), [dots] · [blink] = 코어 `TX` 비트: b0 = 첫 글자 ~ b4 = 끝 글자 (예 `T2.1CH` 점 0x02).
 * [lost] = 연속 응답 실패 (화면 흐리게, 폴링은 계속).
 */
data class TuneUi(
    val phase: TunePhase = TunePhase.Idle,
    val text: String = BLANK,
    val dots: Int = 0,
    val blink: Int = 0,
    val lost: Boolean = false,
    val notice: String? = null,
) {
    fun dotAt(i: Int): Boolean = (dots shr i) and 1 == 1
    fun blinkAt(i: Int): Boolean = (blink shr i) and 1 == 1

    companion object { const val BLANK = "     " }
}

/** 링크 실패 문구 (단어만, FT-20, 공용 표). */
fun failureText(f: LinkFailure): String = AgvErrors.linkFailure(f)

/** 진입 · 키 · 표시 폴링 · 정지 · 재부팅. 호출은 내부 잠금으로 한 번에 하나씩 처리한다. */
class TuneModel(private val link: TuneLink, private val lostAfter: Int = 3) {
    private val _ui = MutableStateFlow(TuneUi())
    val ui: StateFlow<TuneUi> = _ui.asStateFlow()
    private val lock = Mutex()
    private var misses = 0

    suspend fun enter() = lock.withLock {
        val err = result(MgmtRequest.TuneEnter)
        if (err != null) { _ui.update { it.copy(notice = err) }; return@withLock }
        misses = 0
        _ui.update { TuneUi(phase = TunePhase.Active) }
        pollLocked()
    }

    /** 키 전송 뒤 바로 표시를 다시 읽는다. 2 s 무통신 뒤 코어가 키 입력을 풀면(`NG 모드`) `TA` 다시 뒤 한 번 더. */
    suspend fun key(key: Int) = lock.withLock {
        if (_ui.value.phase != TunePhase.Active) return@withLock
        var err = result(MgmtRequest.TuneKey(key))
        if (err == AgvErrors.ngReason(NG_MODE) && result(MgmtRequest.TuneEnter) == null) err = result(MgmtRequest.TuneKey(key))
        _ui.update { it.copy(notice = err) }
        if (err == null) pollLocked()
    }

    suspend fun poll() = lock.withLock { if (_ui.value.phase == TunePhase.Active) pollLocked() }

    /** 정지 스위치 (정지는 항상 허용). */
    suspend fun stop() = lock.withLock {
        _ui.update { it.copy(notice = result(MgmtRequest.Switch(MgmtRequest.STOP))) }
    }

    /** 재부팅 요청. 수락되면 튜닝 종료. */
    suspend fun reboot() = lock.withLock {
        val err = result(MgmtRequest.Reboot)
        _ui.update { if (err == null) it.copy(phase = TunePhase.Ended, notice = null) else it.copy(notice = err) }
    }

    fun clearNotice() = _ui.update { it.copy(notice = null) }

    private suspend fun pollLocked() {
        when (val r = link.mgmt(MgmtRequest.TuneDisplay)) {
            is LinkResult.Ok -> when (val v = r.value) {
                is MgmtReply.TuneText -> {
                    misses = 0
                    _ui.update { it.copy(text = v.text, dots = v.dots, blink = v.blink, lost = false) }
                }
                is MgmtReply.Ng -> _ui.update { it.copy(phase = TunePhase.Ended, notice = AgvErrors.ngReason(v.reason)) }
                else -> miss()
            }
            is LinkResult.Fail -> miss()
        }
    }

    private companion object {
        /** `MGMT_NG_MODE`. */
        const val NG_MODE = 2
    }

    private fun miss() {
        if (++misses >= lostAfter) _ui.update { it.copy(lost = true) }
    }

    /** 결과 응답 한 번. 성공이면 null, 아니면 문구. */
    private suspend fun result(req: MgmtRequest): String? = when (val r = link.mgmt(req)) {
        is LinkResult.Fail -> failureText(r.failure)
        is LinkResult.Ok -> when (val v = r.value) {
            is MgmtReply.Ng -> AgvErrors.ngReason(v.reason)
            is MgmtReply.Result -> if (v.code == 0) null else AgvErrors.ngReason(v.code)
            else -> "응답 오류"
        }
    }
}
