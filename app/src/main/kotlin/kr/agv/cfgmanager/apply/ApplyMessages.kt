package kr.agv.cfgmanager.apply

import kr.agv.cfgmanager.core.bridge.WifiReason
import kr.agv.cfgmanager.core.workflows.ApplyFailure
import kr.agv.cfgmanager.core.workflows.ApplyOutcome
import kr.agv.cfgmanager.core.workflows.ApplyResult
import kr.agv.cfgmanager.core.workflows.ApplyStep

/** 결과 카드의 다음 행동. 버튼 문구와 동작은 화면에서 정한다. */
/** [NextAgv]: 연속 모드에서 다음 호기로 (보드 탭으로 돌아가며 번호를 넘긴다). [Restore]: 적용 직전 값으로 되돌린다. */
enum class ResultAction { NextAgv, NextBoard, Retry, Console, Reboot, Boards, CloseSetup, Restore, Dismiss }

/** 결과 카드 한 장의 문구. 무엇 · 왜 · 다음 행동 (docs/DEVELOPMENT_PLAN.md 9). */
data class ResultView(
    val title: String,
    val step: String?,
    val cause: String,
    val success: Boolean,
    val actions: List<ResultAction>,
)

/** 적용 결과를 카드 문구로 바꾼다. 예외 원문은 넣지 않는다. */
object ApplyMessages {

    fun stepLabel(step: ApplyStep): String = when (step) {
        ApplyStep.Validate -> "설정 확인"
        ApplyStep.SendSet -> "설정 전송"
        ApplyStep.ReadBack -> "되읽기"
        ApplyStep.Save -> "저장"
        ApplyStep.Reboot -> "재부팅"
        ApplyStep.WaitReady -> "재연결"
        ApplyStep.VerifyWifi -> "Wi-Fi 확인"
        ApplyStep.Done -> "완료"
    }

    /** [nextAgv] 가 있으면 연속 모드 중이다. 성공 카드의 기본 버튼은 [ResultAction.NextAgv] 가 된다. */
    fun view(result: ApplyResult, nextAgv: Int? = null, restorable: Boolean = false): ResultView {
        // 어떤 결과 카드든 설정 화면으로 돌아갈 [확인] 이 있어야 한다 (없으면 오류 카드에서 갇힌다).
        val raw = baseView(result, nextAgv)
        val base = if (ResultAction.Dismiss in raw.actions) raw else raw.copy(actions = raw.actions + ResultAction.Dismiss)
        val applied = result.outcome == ApplyOutcome.Applied || result.outcome == ApplyOutcome.SavedOnly
        if (!restorable || !applied) return base
        // 되돌리기는 확인 버튼 바로 앞의 맨 아래 보조 행동이다 (주요 행동과 떨어뜨린다).
        return base.copy(actions = base.actions.filter { it != ResultAction.Dismiss } + ResultAction.Restore + ResultAction.Dismiss)
    }

    private fun baseView(result: ApplyResult, nextAgv: Int?): ResultView = when (val outcome = result.outcome) {
        ApplyOutcome.Applied -> ResultView(
            title = "적용 완료",
            step = null,
            cause = "저장 · 재부팅 · Wi-Fi 연결 완료",
            success = true,
            // 다음 보드로 가는 것이 현장에서 가장 흔한 다음 행동이다. 연속 모드가 아니어도 첫 버튼으로 둔다.
            actions = if (nextAgv != null) {
                listOf(ResultAction.NextAgv, ResultAction.CloseSetup, ResultAction.Dismiss)
            } else {
                listOf(ResultAction.NextBoard, ResultAction.CloseSetup, ResultAction.Dismiss)
            },
        )
        ApplyOutcome.SavedOnly -> ResultView(
            title = "저장 완료 · 재부팅 안 함",
            step = null,
            cause = "재부팅 후 적용",
            success = true,
            actions = if (nextAgv != null) {
                listOf(ResultAction.NextAgv, ResultAction.Reboot, ResultAction.Dismiss)
            } else {
                listOf(ResultAction.Reboot, ResultAction.NextBoard, ResultAction.Dismiss)
            },
        )
        ApplyOutcome.NoChange -> ResultView(
            title = "변경 없음",
            step = null,
            cause = "보드 설정과 입력값 동일",
            success = true,
            actions = listOf(ResultAction.Dismiss),
        )
        is ApplyOutcome.Cancelled -> ResultView(
            title = "취소",
            step = stepLabel(outcome.step),
            cause = "저장 전 · 저장 설정 변동 없음 · 편집 중 값은 재부팅 시 삭제",
            success = false,
            actions = listOf(ResultAction.Retry, ResultAction.Dismiss),
        )
        is ApplyOutcome.Failed -> failure(outcome.step, outcome.failure)
    }

    private fun failure(step: ApplyStep, failure: ApplyFailure): ResultView {
        val saved = step.ordinal >= ApplyStep.Save.ordinal
        return when (failure) {
            is ApplyFailure.NotReady -> ResultView(
                "적용 불가", stepLabel(step), failure.reason, false,
                listOf(ResultAction.Boards, ResultAction.Dismiss),
            )
            is ApplyFailure.InvalidValue -> ResultView(
                "${failure.key.wire} 값 거부",
                stepLabel(step),
                "저장 안 함 · 세팅 탭에서 ${failure.key.wire} 수정 후 재적용",
                false,
                listOf(ResultAction.Retry, ResultAction.Console),
            )
            is ApplyFailure.Timeout -> ResultView(
                "장치 응답 없음",
                stepLabel(step),
                "명령 ${failure.redactedLine} 응답 없음 · 2회 시도 · 거리·설정 모드 확인",
                false,
                listOf(ResultAction.Retry, ResultAction.Console),
            )
            is ApplyFailure.Disconnected -> ResultView(
                "연결 끊김",
                stepLabel(step),
                if (saved) {
                    "저장 여부 불확실 · 진단 탭 상태(stat) 확인"
                } else {
                    "저장 안 함 · 세팅 탭에서 재연결 후 재적용"
                },
                false,
                if (saved) listOf(ResultAction.Console, ResultAction.Boards) else listOf(ResultAction.Retry, ResultAction.Boards),
            )
            is ApplyFailure.ReadBackMismatch -> ResultView(
                "되읽기 값 불일치",
                stepLabel(step),
                "불일치 항목: ${failure.keys.joinToString { it.wire }} · 저장 안 함",
                false,
                listOf(ResultAction.Retry, ResultAction.Console),
            )
            is ApplyFailure.UnreadableConfig -> ResultView(
                "장치 설정 읽기 실패",
                stepLabel(step),
                "cfg 응답 해석 실패 · 저장 안 함 · 콘솔에서 응답 확인",
                false,
                listOf(ResultAction.Retry, ResultAction.Console),
            )
            is ApplyFailure.SaveFailed -> ResultView(
                "저장 실패",
                stepLabel(step),
                "${failure.detail} · 재부팅 안 함",
                false,
                listOf(ResultAction.Retry, ResultAction.Console),
            )
            is ApplyFailure.RebootRefused -> ResultView(
                "재부팅 불가",
                stepLabel(step),
                "메인보드 펌웨어 굽는 중 · 저장 완료 · 종료 후 [재부팅]",
                false,
                listOf(ResultAction.Reboot, ResultAction.Console),
            )
            ApplyFailure.ReconnectTimeout -> ResultView(
                "재부팅 후 보드 안 보임",
                stepLabel(step),
                "저장 완료 · 전원·거리 확인 후 세팅 탭에서 재검색",
                false,
                listOf(ResultAction.Boards),
            )
            is ApplyFailure.WifiDown -> ResultView(
                "Wi-Fi 연결 실패",
                stepLabel(step),
                "저장 완료 · ${wifiCause(failure.reason)}",
                false,
                listOf(ResultAction.Console),
            )
            is ApplyFailure.WifiIpMismatch -> ResultView(
                "Wi-Fi IP 불일치",
                stepLabel(step),
                "장치 IP ${failure.actual} · 설정 IP ${failure.expected} · 저장 완료",
                false,
                listOf(ResultAction.Console),
            )
            is ApplyFailure.Unexpected -> ResultView(
                "예상 외 응답",
                stepLabel(step),
                "${failure.redactedLine} 응답 해석 실패 · 장치 응답: ${replySnippet(failure.reply)} · 콘솔 확인",
                false,
                listOf(ResultAction.Console),
            )
        }
    }

    /** Wi-Fi 끊김 사유 문구 (9.3). 사유를 모르면 그렇다고 말한다. */
    fun wifiCause(reason: Int?): String {
        if (reason == null) return "끊김 사유 불명 · 진단 탭에서 상태 확인"
        val info = WifiReason.describe(reason)
        return "사유 ${info.code}${info.name?.let { " ($it)" }.orEmpty()}: ${info.message}"
    }
}

/** 해석하지 못한 응답을 카드에 한 줄로 보인다 (줄바꿈은 " / ", 길면 자른다). 비밀번호는 응답에 실리지 않는다. */
private fun replySnippet(reply: String): String {
    val oneLine = reply.split('\n', '\r').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" / ")
    return if (oneLine.isEmpty()) "(빈 응답)" else if (oneLine.length > 120) oneLine.take(120) + "…" else "\"$oneLine\""
}
