package kr.agv.cfgmanager.ui.vehicle

import kr.agv.cfgmanager.core.agv.AgvErrors
import kr.agv.cfgmanager.core.agv.MgmtReply

/** 차량 탭에서 여는 화면 (상태 화면의 기능 메뉴). */
enum class VehicleFeature(val label: String) {
    Drive("조종"),
    Io("IO"),
    Param("파라미터"),
    Tune("튜닝"),
}

/** 상태 카드 색 계열: 주행 = 정상색, 오류 = 알람색, 그 밖 = 중립. */
enum class Tone { Run, Idle, Alarm }

data class StatusTile(val label: String, val value: String, val unit: String)

/** 최근 태그 한 줄. [atMs] = 앱이 처음 본 시각 (FT-43), 모르면 null. */
data class TagStamp(val tag: Int, val atMs: Long?)

/** `ST` 응답을 화면 글자로 옮긴 결과 (계획서 4.10절 문구). */
data class VehicleView(
    val modeLabel: String,
    val title: String,
    val subtitle: String?,
    val tone: Tone,
    /** m/min, 소수 한 자리. */
    val speed: String,
    val tiles: List<StatusTile>,
    val errorCode: Int,
    val canStart: Boolean,
    val canClear: Boolean,
) {
    val hasError get() = errorCode != 0
}

object VehicleModel {
    private val modes = listOf("자동", "수동", "파라미터", "원격", "튜닝", "IO 시험")

    // flags: b0 주행 · b1 정지 중 · b2 시퀀스 · b3 비상정지 · b6 STOP 스위치
    private const val RUN = 1
    private const val STOPPING = 2
    private const val START_BLOCK = 0x4F

    fun view(s: MgmtReply.Status): VehicleView {
        val err = listOf(s.systemErr, s.stopErr, s.actionErr).firstOrNull { it != 0 } ?: 0
        val running = s.flags and RUN != 0
        val (title, tone) = when {
            err != 0 -> AgvErrors.errorLabel(err) to Tone.Alarm
            s.flags and STOPPING != 0 -> "정지" to Tone.Idle
            running -> "주행" to Tone.Run
            else -> "대기" to Tone.Idle
        }
        val subtitle = when {
            err != 0 -> AgvErrors.errorName(err).takeIf { it != title }
            running && s.step > 0 -> "스텝 ${s.step}"
            else -> null
        }
        return VehicleView(
            modeLabel = modes.getOrElse(s.mode) { "모드 ${s.mode}" },
            title = title,
            subtitle = subtitle,
            tone = tone,
            speed = tenths(s.speed10),
            tiles = listOf(
                StatusTile("설정속도", "${s.setSpeed}", "m/min"),
                StatusTile("스테이션", "${s.station}", ""),
                StatusTile("태그 수", "${s.tagCount}", ""),
                StatusTile("배터리", tenths(s.batteryDv), "V"),
                StatusTile("배터리", "${s.batteryPercent}", "%"),
                StatusTile("정지거리", "${s.stopCm}", "cm"),
            ),
            errorCode = err,
            canStart = s.mode == 0 && err == 0 && s.flags and START_BLOCK == 0,
            canClear = err != 0 && !running,
        )
    }

    private fun tenths(v: Int) = "${v / 10}.${v % 10}"

    /**
     * 새 태그 목록(최신이 앞)에 시각을 붙인다. 이전 목록의 앞 일부가 밀려 나간 것으로 보고
     * 겹치는 항목은 이전 시각을 잇고, 새로 들어온 항목만 [now]. 첫 읽기는 시각을 모른다. 0 은 빈 칸.
     */
    fun stampTags(prev: List<TagStamp>, tags: List<Int>, now: Long): List<TagStamp> {
        val cur = tags.filter { it != 0 }
        val fresh = if (prev.isEmpty()) -1 else (0..cur.size).first { k ->
            val keep = cur.drop(k)
            keep.size <= prev.size && keep.indices.all { keep[it] == prev[it].tag }
        }
        return cur.mapIndexed { i, tag ->
            when {
                fresh < 0 -> TagStamp(tag, null)
                i < fresh -> TagStamp(tag, now)
                else -> TagStamp(tag, prev[i - fresh].atMs)
            }
        }
    }

    fun ageText(ageMs: Long?): String = when {
        ageMs == null -> ""
        ageMs < 5_000 -> "방금"
        ageMs < 60_000 -> "${ageMs / 1000}초 전"
        ageMs < 3_600_000 -> "${ageMs / 60_000}분 전"
        else -> "${ageMs / 3_600_000}시간 전"
    }
}
