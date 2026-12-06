package kr.agv.cfgmanager.core.agv

import kr.agv.cfgmanager.core.bridge.Capabilities
import kr.agv.cfgmanager.core.bridge.ResponseParsers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FeatureGateTest {
    private fun id(version: String) = MgmtReply.Id(version, 1, 1, 143, 1, 32, 7)

    @Test
    fun `코어 0_69_0 미만은 구버전`() {
        assertEquals(CoreGate.Old("0.67.0"), FeatureGate.core(id("0.67.0")))
        assertEquals(CoreGate.Old("0.68.9"), FeatureGate.core(id("0.68.9")))
        assertEquals(CoreGate.Ok("0.69.0"), FeatureGate.core(id("0.69.0")))
        assertEquals(CoreGate.Ok("0.70.1"), FeatureGate.core(id("0.70.1")))
        assertEquals(CoreGate.Ok("1.0.0"), FeatureGate.core(id("1.0.0")))
    }

    @Test
    fun `브리지 agv 는 help 에 있고 버전 0_10_0 이상이어야 한다`() {
        val withAgv = Capabilities(agv = true)
        assertTrue(FeatureGate.bridgeSupportsAgv("0.10.0", withAgv))
        assertTrue(FeatureGate.bridgeSupportsAgv("0.10.1", withAgv))
        assertFalse(FeatureGate.bridgeSupportsAgv("0.9.2", withAgv), "버전 미만이면 help 에 있어도 미지원")
        assertFalse(FeatureGate.bridgeSupportsAgv("0.10.0", Capabilities()), "help 에 없으면 미지원")
        assertTrue(FeatureGate.bridgeSupportsAgv(null, withAgv), "버전을 못 읽으면 help 만 본다")
        assertTrue(FeatureGate.bridgeSupportsAgv("0.10.0-dev", withAgv))
    }

    @Test
    fun `help 줄에서 agv 를 찾는다`() {
        val with = "cfg | set <key> <value> | save | reboot | stat | setup [on|off] | dsp [ver|apply] | agv <frame> | defaults"
        assertTrue(ResponseParsers.parseHelp(with).agv)
        assertFalse(ResponseParsers.parseHelp(with.replace(" | agv <frame>", "")).agv)
    }

    @Test
    fun `숫자 비교는 자리별`() {
        assertTrue(FeatureGate.atLeast("0.10.0", "0.9.9"))
        assertFalse(FeatureGate.atLeast("0.9.9", "0.10.0"))
        assertTrue(FeatureGate.atLeast("0.69", "0.69.0"))
        assertFalse(FeatureGate.atLeast("x.1", "0.1.0"))
    }
}
