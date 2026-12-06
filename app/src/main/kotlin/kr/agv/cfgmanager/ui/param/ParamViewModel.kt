package kr.agv.cfgmanager.ui.param

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kr.agv.cfgmanager.AppContainer
import kr.agv.cfgmanager.core.agv.AgvFrame
import kr.agv.cfgmanager.core.agv.AgvLink
import kr.agv.cfgmanager.core.agv.LinkResult
import kr.agv.cfgmanager.core.agv.MgmtReply
import kr.agv.cfgmanager.core.agv.MgmtRequest
import kr.agv.cfgmanager.core.agv.ParamEditor
import kr.agv.cfgmanager.core.bridge.BridgeChannelException
import kr.agv.cfgmanager.core.bridge.BridgeCommands
import kr.agv.cfgmanager.core.bridge.ConfigKey
import kr.agv.cfgmanager.session.BoardName

/** 호기번호(`ID_`) 변경 뒤 브리지 호기 맞춤 제안 (FT-37). */
data class IdChange(val from: Int, val to: Int)

data class ParamUi(
    val group: Int = 0,
    val items: List<ParamItem> = emptyList(),
    val loading: Boolean = true,
    val error: ParamFail? = null,
    /** 쓰기 불가 사유 (FT-33). null = 쓸 수 있음. */
    val block: ParamFail? = null,
    val editing: ParamItem? = null,
    /** 위험 항목 확인 대기: 항목 · 새 값 (FT-34). */
    val confirm: Pair<ParamItem, Int>? = null,
    val saving: Boolean = false,
    val saveError: ParamFail? = null,
    val bridgeAsk: IdChange? = null,
    val notice: String? = null,
    val agvId: Int = 1,
    val coreVersion: String? = null,
)

/** `INT` 초기화 값 (FT-34 위험값). */
private const val INT_RESET = 77

/** 이름 · 한계 고정 정보는 앱 실행 동안 보관한다 (키: 주소 + 코어 버전 + 이미지 종류). */
private val paramCaches = HashMap<String, MutableMap<Int, ParamStatic>>()

class ParamViewModel(private val container: AppContainer) : ViewModel() {

    private val session = container.session
    private val _ui = MutableStateFlow(ParamUi(agvId = initialAgv()))
    val ui: StateFlow<ParamUi> = _ui.asStateFlow()

    private var agvIdNow: Int = _ui.value.agvId

    private val developer: Boolean get() = container.settings.current.developerOptions

    init {
        // 개발자 옵션을 바꾸면 목록을 다시 읽는다.
        viewModelScope.launch {
            container.settings.settings.map { it.developerOptions }.distinctUntilChanged().drop(1).collect { load() }
        }
        // 첫 읽기는 화면 ON_RESUME (ParamRoute) 이 한다
    }

    private fun initialAgv(): Int {
        val s = session.state.value
        return container.mainboardAgv() ?: BoardName.agvNumber(s.name.orEmpty()) ?: 1
    }

    fun selectGroup(index: Int) {
        if (index == _ui.value.group) return
        _ui.value = _ui.value.copy(group = index, items = emptyList(), editing = null)
        load()
    }

    /** 현재 묶음을 다시 읽는다 (`PR`, 이름 정보는 보관 값). */
    fun load() {
        val group = _ui.value.group
        _ui.value = _ui.value.copy(loading = true, error = null)
        viewModelScope.launch {
            val res = exclusive { r, link -> loadWithProbe(r, link, group) }
            val cur = _ui.value
            if (cur.group != group) return@launch
            _ui.value = when (res) {
                is Out.Done -> {
                    val (load, block) = res.value
                    when (load) {
                        is ParamLoad.Ok -> cur.copy(
                            loading = false, items = load.items, error = null, block = block,
                            coreVersion = load.coreVersion, agvId = agvIdNow,
                        )
                        is ParamLoad.Fail -> cur.copy(loading = false, items = emptyList(), error = load.why)
                    }
                }
                is Out.Fail -> cur.copy(loading = false, items = emptyList(), error = res.why)
            }
        }
    }

    /** 응답 없음이면 `M ID` 호기 와일드카드로 실제 호기를 찾아 한 번 더 읽는다 (FT-37). */
    private suspend fun loadWithProbe(repo: ParamRepository, link: AgvLink, group: Int): Pair<ParamLoad, ParamFail?> {
        var load = repo.load(group + 1, developer)
        if (load is ParamLoad.Fail && load.why == ParamFail.NoReply) {
            val found = probeAgv(link)
            if (found != null && found != link.agvId) {
                link.agvId = found
                agvIdNow = found
                container.noteMainboardAgv(found) // 차량 탭 · 다른 화면도 같은 호기
                load = repo.load(group + 1, developer)
            }
        }
        return load to if (load is ParamLoad.Ok) repo.block() else null
    }

    private suspend fun probeAgv(link: AgvLink): Int? {
        val keep = link.agvId
        link.agvId = AgvFrame.WILDCARD_AGV
        val r = link.mgmt(MgmtRequest.Id)
        link.agvId = keep
        return ((r as? LinkResult.Ok)?.value as? MgmtReply.Id)?.agvId
    }

    fun edit(item: ParamItem) {
        if (item.editor == ParamEditor.ReadOnly) return
        _ui.value = _ui.value.copy(editing = item, saveError = null)
    }

    fun closeEdit() {
        _ui.value = _ui.value.copy(editing = null, confirm = null, saveError = null)
    }

    /** [저장]: 위험 항목은 확인 팝업을 먼저 (FT-34). */
    fun save(value: Int) {
        val item = _ui.value.editing ?: return
        if (_ui.value.saving || _ui.value.block != null) return
        if (item.needsConfirm(value)) _ui.value = _ui.value.copy(confirm = item to value) else write(item, value)
    }

    fun confirmSave() {
        val (item, value) = _ui.value.confirm ?: return
        _ui.value = _ui.value.copy(confirm = null)
        write(item, value)
    }

    fun dismissConfirm() {
        _ui.value = _ui.value.copy(confirm = null)
    }

    private fun write(item: ParamItem, value: Int) {
        _ui.value = _ui.value.copy(saving = true, saveError = null)
        viewModelScope.launch {
            val res = exclusive { r, _ -> r.write(item, value) }
            val cur = _ui.value
            when (res) {
                is Out.Fail -> _ui.value = cur.copy(saving = false, saveError = res.why)
                is Out.Done -> when (val w = res.value) {
                    is ParamWrite.Failed -> _ui.value = cur.copy(saving = false, saveError = w.why)
                    is ParamWrite.Saved -> {
                        val items = cur.items.map { if (it.index == item.index) it.copy(value = w.value) else it }
                        var next = cur.copy(saving = false, items = items, editing = null)
                        if (item.name == "ID_" && w.value != item.value) {
                            agvIdNow = w.value
                            container.noteMainboardAgv(w.value)
                            next = next.copy(agvId = w.value, bridgeAsk = IdChange(item.value, w.value))
                        }
                        // INT 77: 코어가 통신(CML) 0 · ID_ 0 으로 초기화 → 브리지와 호기 불일치, 다시 읽어도 응답 없음
                        if (item.name == "INT" && value == INT_RESET) {
                            next = next.copy(items = emptyList(), error = ParamFail.Reset)
                        }
                        _ui.value = next
                        if (item.name == "INT" && value != INT_RESET) load()
                    }
                }
            }
        }
    }

    /** 브리지 호기를 `ID_` 새 값에 맞춘다: `set agv` → `save` (재부팅 뒤 적용). */
    fun applyBridgeAgv() {
        val change = _ui.value.bridgeAsk ?: return
        _ui.value = _ui.value.copy(bridgeAsk = null)
        viewModelScope.launch {
            val notice = try {
                session.withExclusive { ch ->
                    val line = (BridgeCommands.set(ch.kind, ConfigKey.AGV, change.to.toString()) as? BridgeCommands.SetLine.Ok)?.line
                    if (line == null) "실패" else {
                        ch.exec(line)
                        ch.exec(BridgeCommands.save())
                        "브리지 ${change.to}호 저장 · 재부팅 필요"
                    }
                }
            } catch (_: BridgeChannelException) {
                "실패"
            }
            _ui.value = _ui.value.copy(notice = notice)
        }
    }

    fun dismissBridgeAsk() {
        _ui.value = _ui.value.copy(bridgeAsk = null)
    }

    fun clearNotice() {
        _ui.value = _ui.value.copy(notice = null)
    }

    /** 전체 값 파일 본문 (FT-36): 묶음 5개를 모두 읽는다. null = 읽기 실패. */
    suspend fun dumpAll(): String? {
        val res = exclusive { r, link ->
            val all = mutableListOf<ParamItem>()
            var version = "?"
            for (g in 1..5) {
                val l = r.load(g, developer) as? ParamLoad.Ok ?: return@exclusive null
                version = l.coreVersion
                all += l.items
            }
            paramDump(link.agvId, version, all)
        }
        return (res as? Out.Done)?.value
    }

    private sealed interface Out<out T> {
        data class Done<T>(val value: T) : Out<T>
        data class Fail(val why: ParamFail) : Out<Nothing>
    }

    /** 세션 잠금 안에서 `AgvLink` · 저장소를 만들어 [body] 를 돈다 (짧은 교환, 작업 중 표시 없음). */
    private suspend fun <T> exclusive(body: suspend (ParamRepository, AgvLink) -> T): Out<T> = try {
        session.exchange { ch ->
            val link = AgvLink(ch, agvIdNow)
            val repo = ParamRepository({ link.mgmt(it) }, paramCaches, session.state.value.address.orEmpty())
            Out.Done(body(repo, link))
        }
    } catch (_: BridgeChannelException) {
        Out.Fail(ParamFail.NotConnected)
    }
}
