package kr.agv.cfgmanager.core.profiles

import kr.agv.cfgmanager.core.util.Ipv4
import kr.agv.cfgmanager.core.util.utf8Length

/** 프로필 편집 화면의 항목. 문구를 항목 아래에 붙이는 데 쓴다. */
enum class ProfileField { Name, Ssid, IpRule, Mask, Gw, Dns, Dns2, Server, ServerPort, LocalPort, RfidDst, RfidPort, MainBaud, RfidBaud, HbMs, BlePassword }

data class ProfileIssue(val field: ProfileField, val isError: Boolean, val text: String)

/**
 * 프로필 값 검사 (편집 화면 저장 전). 브리지 검증 규칙 중 프로필에 있는 값만 본다.
 * 호기 번호는 프로필에 없으므로 IP 규칙은 1~99 전체가 1~254 안에 드는지로 본다.
 */
object ProfileValidator {

    fun validate(profile: Profile): List<ProfileIssue> {
        val issues = mutableListOf<ProfileIssue>()
        fun error(field: ProfileField, text: String) { issues += ProfileIssue(field, true, text) }
        fun warn(field: ProfileField, text: String) { issues += ProfileIssue(field, false, text) }

        if (profile.name.isBlank()) error(ProfileField.Name, "이름 입력 필요")

        val ssidBytes = profile.ssid.utf8Length()
        when {
            ssidBytes > 32 -> error(ProfileField.Ssid, "SSID 최대 32바이트 · 현재 ${ssidBytes}바이트")
            profile.ssid.isEmpty() -> warn(ProfileField.Ssid, "SSID 없음 · 적용 시 입력")
        }

        when (val rule = profile.ipRule) {
            is IpRule.Offset -> {
                if (Ipv4.parse(rule.baseNetwork) == null) {
                    error(ProfileField.IpRule, "기준 네트워크 형식 오류")
                } else {
                    val low = IpRuleCalculator.compute(rule, 1)
                    val high = IpRuleCalculator.compute(rule, 99)
                    if (low is IpComputation.OutOfRange || high is IpComputation.OutOfRange) {
                        warn(ProfileField.IpRule, "오프셋 ${rule.offset} · 일부 호기 IP 1~254 초과")
                    }
                }
            }
            IpRule.Dhcp, IpRule.Manual -> Unit
        }

        when (Ipv4.isContiguousMask(profile.mask)) {
            null -> error(ProfileField.Mask, "마스크 형식 오류 (예: 255.255.255.0)")
            false -> warn(ProfileField.Mask, "마스크 비연속")
            true -> if (profile.mask == "0.0.0.0") error(ProfileField.Mask, "마스크 0.0.0.0 불가")
        }
        if (!Ipv4.isValid(profile.gw)) error(ProfileField.Gw, "게이트웨이 형식 오류")
        dnsCheck(profile.dns, ProfileField.Dns, ::error)
        dnsCheck(profile.dns2, ProfileField.Dns2, ::error)
        if (!Ipv4.isValid(profile.server) || profile.server == "0.0.0.0") {
            error(ProfileField.Server, "서버 IP 형식 오류")
        }
        portCheck(profile.serverPort, ProfileField.ServerPort, ::error)
        portCheck(profile.localPort, ProfileField.LocalPort, ::error)
        if (profile.rfidDst != "off" && !Ipv4.isValid(profile.rfidDst)) {
            error(ProfileField.RfidDst, "RFID 송신 IP 또는 off")
        }
        portCheck(profile.rfidPort, ProfileField.RfidPort, ::error)
        baudCheck(profile.mainBaud, ProfileField.MainBaud, ::error)
        baudCheck(profile.rfidBaud, ProfileField.RfidBaud, ::error)
        if (profile.hbMs != 0 && profile.hbMs !in 100..2000) {
            error(ProfileField.HbMs, "heartbeat 0(끔) 또는 100~2000 ms")
        }
        if (profile.blePassword.isEmpty()) {
            warn(ProfileField.BlePassword, "BLE 비밀번호 없음 · 연결 시 입력")
        }
        return issues
    }

    fun hasErrors(issues: List<ProfileIssue>): Boolean = issues.any { it.isError }

    private fun dnsCheck(value: String, field: ProfileField, error: (ProfileField, String) -> Unit) {
        if (value == "auto") return
        if (!Ipv4.isValid(value) || value == "0.0.0.0") error(field, "DNS IP 또는 auto")
    }

    private fun portCheck(value: Int, field: ProfileField, error: (ProfileField, String) -> Unit) {
        if (value !in 1..65535) error(field, "포트 1~65535")
    }

    private fun baudCheck(value: Int, field: ProfileField, error: (ProfileField, String) -> Unit) {
        if (value !in 1200..1000000) error(field, "보드레이트 1200~1000000")
    }
}
