# AFT 확장 구현 계획: 조종 · IO · 파라미터 · 상태 · 튜닝

- 작성일: 2026-12-05
- 상태: 계획 (코드 수정 없음)
- 실행: superpowers:subagent-driven-development 또는 superpowers:executing-plans, 단계별 체크박스(`- [ ]`) 추적
- 결정 목록: `docs/FIELD_TOOL_DECISIONS.md` (본문은 `FT-nn` 번호로만 참조)
- 목업: `docs/mockups/joystick/01`\~`09`, `docs/mockups/param/10`\~`13`, `docs/mockups/status/20`\~`21`

**Goal:** FND 조작 전부를 앱에서 수행 (FT-01). 조종 · IO · 파라미터 · 상태 · 시작/정지/오류 해제 · 튜닝

**Architecture:** 앱(`:core` 프레임 조립) → BLE(NUS 텍스트 줄) → 브리지(`agv` 통과 명령) → UART → DSP(`J` 20바이트 조종 프레임, `M` 가변 관리 프레임)

**Tech Stack:** Kotlin · Jetpack Compose M3 · JVM 단위 시험 / ESP-IDF C / TMS320F2808 C · gcc 호스트 시험

---

## 0. 저장소와 기준 버전

| 저장소 | 경로 | 기준 | 권한 |
|---|---|---|---|
| AFT | `C:\Users\ioi\src\AGV_CFG_Manager` | v1.2.5 (`main`) | 수정 대상 |
| 브리지 | `Leepy0/AGV_Wifi_Bridge` (로컬 정식 클론 없음) | 0.9.1 (`762657c`) | 읽기 전용, 변경은 BR 요청 (FT-46) |
| DSP 코어 | `C:\Users\ioi\src\AGV_DCU_Core` | v0.67.0 (`master`, 공개) | 수정 대상 |
| DSP 앱 | `C:\Users\ioi\src\AGV_DCU_App` | 80차 이미지 (`master`, 사내) | 수정 대상 |

## 1. Global Constraints

- 브리지 저장소: 읽기 전용, 변경은 `docs/BRIDGE_CHANGE_REQUESTS.md` BR-11\~BR-14 항목 추가 뒤 사용자 승인 (FT-46)
- 공개 코어: 사이트 이름 · 레거시 내용 금지, 규격은 범용 표현만
- AFT 로직: 전부 `:core` (순수 JVM), BLE · 저장 · UI 는 `:app`, `allWarningsAsErrors` 유지
- 새 의존성 없음 (`google()` · `mavenCentral()` · `third_party/` 만)
- 화면 문구: 단어 위주, 설명 문장 · 힌트 금지, 위험 동작은 확인 팝업 (`ConfirmDialog`)
- 같은 줄 버튼 같은 크기 (`PrimaryActionRow`), 강조는 색만 (`ActionStyle`, `AgvTheme.status`)
- 색 · 간격 · 글꼴: `ui/theme` 토큰만, 새 크기는 `AgvSizes` 에 추가
- 파라미터 표시: 번호 아닌 FND 이름 (DRS · DCC · ID_ 등), FND 메뉴 · t1 · 문서와 같은 이름 · 자릿수
- 비밀번호 · 사내 IP 문서 · 시험 자료 금지 (예시 `192.168.10.x`)
- 코드 주석 · 커밋에 모델 이름 금지, 문서 범위 표기 `\~`, "버전" 용어 사용
- 구버전 호환: 브리지 0.9.1 이하 · DSP v0.67 이하에서 앱 기존 기능 그대로, 새 메뉴는 비활성

## 2. Review Focus

1. BLE 끊김 · 앱 전환 · 손 뗌에서 300 ms 안 감속 시작 (C4, F6 시험)
2. STOP 스위치 · 비상정지 · 범퍼 · 앰프 오류가 원격 명령보다 우선 (C4 시험)
3. 부호 반전 시 방향 출력 전환이 두 바퀴 0 뒤에만 발생 (C4 시험)
4. 장애물 해제가 만료 · 데드맨 · 나가기에서 반드시 복귀 (C4 시험)
5. 깨진 `J` 프레임(4비트 BCC 통과)이 구동으로 이어지지 않음: CRC-8 · 자리 검사 (C1 시험)
6. 서버(UDP)에서 온 `J` 가 메인보드로 가지 않음 (B2 시험)
7. 파라미터 쓰기 뒤 되읽은 값과 화면 값 일치, 한계 밖 값 거부 (C3, F4 시험)
8. 미지원 브리지 · DSP 에서 앱 무중단, 메뉴 비활성 (F8 시험)

---

## 3. 코드에서 확인한 사실 (추정 근거)

### 3.1 브리지 (0.9.1)

- BLE 명령 경로: `setup_ble.c chr_access` → `setup_wake()` → `setup.c setup_task`(우선순위 2, 100 ms 틱 + 알림 깨움) → `ble_poll()` → `cmd_exec(line, CMD_SRC_LOCAL, …)` → `ble_reply()` + 끝 표시 `>`
- 줄 한도: `CMD_LINE_MAX 200` (setup.c), 응답 버퍼 1024, 줄바꿈 없는 입력 300 ms 유휴 처리 (`LINE_IDLE_US`)
- BLE 는 설정 모드에서만 동작: 버튼 3 s · `setup on` · 재부팅 재개, 단말 연결 중에는 유휴 닫힘 없음 (`setup_task`: `clients() > 0` → `s_idle_since = now`)
- 메인보드 송신: `uart_bridge_send_main()` 프레임 단위 큐(16칸), `FRAME_MAX 256`, 원시 모드(굽기) 중 폐기
- 메인보드 수신: ETX(0x03) 프레임 종료 (`CONFIG_BR_MAIN_ETX_FRAMING`), 콜백 `main.c on_main_frame` → `dsp_ota_observe()` → `net_send_main()`
- 요청/응답 짝 맞춤 선례: `dsp_ota.c app_query()` (`s_wait_msg` + 세마포어, `F` 송신 → `R` 응답 대기)
- 서버 하향: `net_bridge.c net_rx_task` `BR_T_MAIN_DOWN` → `uart_bridge_send_main()` 무검사 통과
- 메인보드로 가는 현장 명령 없음: `cmd.c` 에 `agv` 류 통과 명령 부재
- 호스트 시험: `tests/bridge_util` (`test_cmd.c` 포함), `tests/dsp_ota_host`

### 3.2 DSP 코어 (v0.67.0)

- 수신: `comm.c comm_rx_byte()`(SCI-A ISR) → `frame.c frame_feed()` → 큐 4칸 → `comm_poll()`(10 ms) 종류별 처리 (`E W A N C`)
- 프레임 검사: `frame.c judge()` 길이 20 · 12 만, 종류 `E W A N D`(20) · `C`(12), 호기 일치, BCC 4비트, 자리 검사 `fields_ok()`
- `J` · `M` · `F` 미구현: `mgmt.h` 선언만 존재 (`mgmt_handle` · `mgmt_poll` 정의 없음), `io_force` · `io_force_clear` 선언만 존재
- `M` 규격: `docs/04_통신_계층.md` 6절, 명령 표 `docs/05_게이트웨이_기능.md` 2절 (설계만)
- 수신 차단 구간: `UI_PARAM` 에서 SCI-A 바이트를 가이드센서로 중계(`comm_rx_byte`), `UI_IO_IN` 이상에서 폐기
- 모드: `drive.h ui_mode_t` `UI_AUTO · UI_JOG · UI_PARAM · UI_REMOTE`(미사용) `· UI_IO_IN · UI_IO_OUT`
- 조그: `run.c jog_step()` 입력 = `io_jog_bits()` 4비트, 한쪽 바퀴 구동(`jog_left_only`) 포함, 속도 = `P.jog_speed`(JSP), 경사 = `square_acc()`
- 바퀴 지령: `motor.c jog_wheel_cmd()` · `motor_run()` `RUN_JOG` 분기 → `motor_velocity(D.jog_rpm)`, 방향 = `D.amp_dir`(`MOTION_FWD · BACK · CCW · CW`, `io.c amp_image()`)
- 장애물 · 범퍼: `run.c` `D.obs_f` · `D.obs_b` · `D.obs_use`, `bumper_check()`(`D.vin_out > 0` 조건), `P.for_obs` · `P.back_obs` · `P.for_bumper` · `P.back_bumper`
- 시작 · 정지 · 리셋: `run.c input_filter()` (`start_input()` = `IN_START_SW` 또는 `s_run.start_ext`, 놓는 순간 에지), `stop_switch()`, `reset_and_alarm()` · `run_reset_request()`
- 파라미터: `param.c` `s_limit[]`(한계, 10000 초과 = 자리별), `s_defaults[]`, `s_extra[]`, `param_set()` = 한계 검사 → 저장 → 파생값 → EEPROM
- FND 메뉴: `ui.c` `s_menu[]`(묶음 5개 순서), `s_group_end[]`, `s_view[]`(이름 3글자 + 자릿수), `menu_visible()`, 숨김 3개(ATD · SR · L), 메뉴 제외 8개(ST · SSN · TTY · LUS · TAG · GSR · BRM · OPT), `commit()` = `param_set()`
- 자리별 한계 확인: BPS `{10000, 10055}`, OBS `{10000, 10022}`, TFB `{10000, 10022}`, ASS `{10000, 10066}`
- IO 시험: 전원 투입 시 MODE + UP (`sys.c IO_TEST_KEYS`), 주행 · 통신 중지, 전원 재투입으로 종료
- IO 시험 번호: 입력 1\~16 `io.c s_test_in[]`, 출력 1\~10 `io_test_write()` (8 · 6 · 7 · 1 · 2 · 3 · 9 = 램프 바이트 b0\~b6, 10 = 멜로디), 목업 08 · 09 번호와 일치
- 논리 IO: 입력 `IN_EXT_1..16`(0\~15) · 기본 16개(16\~31) · 앰프 과부하 2(32 · 33), 출력 `OUT_EXT_1..16` · `OUT_LAMP_G..OUT_BRAKE_2`, `io_in_mask()` · `io_out_mask()`
- 튜닝: 전원 투입 시 MODE + SET (`sys.c TUNE_KEYS` → `tune_arm()`), 키 `tune_key()`, 표시 `tune_text()` 5글자, 종료 = 전원 재투입
- 호스트 시험: `tests/run_host.ps1` (gcc, `hal/host`), `host.sci[]` 송수신 버퍼 · `host.bus_out[]` · `host.dac[]` 관찰 가능

### 3.3 AFT (v1.2.5)

- 채널: `core/bridge/IBridgeChannel.exec(line, timeout)` 한 번에 명령 하나, 끝 판정 `ReplyRule.forCommand()`
- BLE 쓰기: `BleBridgeChannel` `WRITE_TYPE_NO_RESPONSE`, MTU 247 요청
- 독점 실행: `session/BridgeSession.withExclusive { channel -> … }` (자동 읽기 · 재연결 차단)
- 가짜 장치: `core/fake/FakeDevice.handle(line)` 명령 분기, `FakeBridgeChannel` 청크 · 끊김 · 무응답 주입
- 앱 수명 컨트롤러 선례: `pkg/PkgController` (화면 이탈 뒤에도 작업 유지)
- 공통 UI: `PrimaryActionRow` · `PrimaryActionButton(style)` · `BottomActionArea` · `InsetSection` · `InsetGroup` · `InsetListItem` · `InsetKeyValueRow` · `HelpButton` · `WarningLine` · `StatePanel` · `StatusBadge` · `SegmentedControl` · `ConfirmDialog(danger)` · `SignalBars`
- 내비게이션: 하단 탭 4개 (`Destinations.kt`), 보조 화면은 `AppRoot.kt` `push(route)`
- 시험 의존성: JUnit 5, `kotlinx-coroutines-test` (`gradle/libs.versions.toml`)

---

## 4. 설계

### 4.1 경로

```
앱 :core            BLE NUS 줄              브리지                 UART            DSP
JoyMixer ─ AgvFrame ─ "agv <본문>\n" ─▶ cmd.c agv ─ STX+본문+ETX ─▶ frame.c ─ comm.c ─ remote.c / mgmt.c
JoyReply ◀─ "R <본문>" + ">" ◀──────── 응답 짝 대기 ◀──────────── 응답 프레임
```

| 방식 | 판단 |
|---|---|
| 앱이 프레임 조립, 브리지는 통과 + 응답 짝 대기 | **채택.** 브리지 변경 최소, 코덱을 JVM 시험으로 검증, BLE · USB 공용 |
| 브리지가 프레임 조립 (`joy <L> <R>`) | 제외. 브리지에 규격 중복, 호기 · BCC 로직 이중 관리 |
| 별도 GATT 특성(바이너리) | 제외. 앱 채널 · 가짜 채널 · USB 경로 재작성 필요 |

### 4.2 브리지 명령 (BR-11)

```
agv <본문>           본문 = 프레임의 STX 다음부터 BCC 까지 (STX · ETX 제외), J 18자 · M 15..79자
R <본문>             DSP 응답 프레임 (STX · ETX 제외)
E timeout            응답 없음 (J 100 ms, M 400 ms)
E busy               메인보드 굽기 · 스테이징 · 원시 모드
E type               첫 글자가 J · M 아님
E len                길이 범위 밖
E txfull             송신 큐 가득
E local_only         UDP 경로
```

- 허용 종류: `J` · `M` 만 (ACS 종류 `E W A N C` 주입 차단)
- 응답 짝: 같은 종류 글자 + 같은 MsgID (자리 3)
- 상향 `J` · `M` 프레임: 서버 전달 제외 (`on_main_frame`)
- 응답 끝: 기존 `>` 줄 그대로 → 앱 `ReplyRule.SingleLine`
- 호기 검사 없음: DSP `frame.c` 가 검사, 호기 변경 직후에도 통과 필요 (FT-37)

### 4.3 공통 프레임 규칙

- STX 0x02, ETX 0x03, 본문 전부 ASCII 인쇄 문자
- BCC: STX 다음부터 BCC 앞까지 합의 하위 4비트 → `0`\~`9` · `A`\~`F` (`frame_checksum()` 과 동일)
- PAN(자리 2): 앱은 `0` 고정, DSP 는 `J` · `M` 에서 값 무시
- MsgID(자리 3): 앱이 `1`\~`9` · `A`\~`F` 순환, 응답이 그대로 반환
- 호기(자리 4\~5): DSP `ID_` 2자리
- 검사 벡터(기존): `H` → `8`, `12345678` → `4`

### 4.4 `J` 요청 (앱 → DSP, 20바이트)

| 자리 | 길이 | 내용 |
|---|---|---|
| 0 | 1 | STX |
| 1 | 1 | `J` |
| 2 | 1 | PAN `0` |
| 3 | 1 | MsgID |
| 4\~5 | 2 | 호기 |
| 6 | 1 | 부명령: `I` 식별(램프 깜박임) · `E` 진입 · `D` 구동 · `S` 정지 · `X` 나가기 |
| 7 | 1 | 왼 바퀴 부호 `+` · `-` |
| 8\~10 | 3 | 왼 바퀴 크기 000\~100 (JSP 대비 %) |
| 11 | 1 | 오른 바퀴 부호 |
| 12\~14 | 3 | 오른 바퀴 크기 000\~100 |
| 15 | 1 | 플래그 16진 1자: b0 장애물 해제 요청, b1 버튼 모드, b2 · b3 = 0 |
| 16\~17 | 2 | CRC-8 (다항식 0x07, 초기 0x00, 반사 없음) 16진 대문자, 범위 자리 1\~15 |
| 18 | 1 | BCC (자리 1\~17) |
| 19 | 1 | ETX |

- `I` · `E` · `X`: 자리 7\~15 = `000000000`
- `S`: 자리 7\~14 = `+000+000`
- DSP 폐기 조건: CRC-8 불일치, 부호 문자 아님, 크기 100 초과, 부명령 미정의, 플래그 b2 · b3 ≠ 0
- CRC-8 검사 벡터: `123456789` → `F4`

검사 벡터 (호기 07, 계산 확인 완료, STX · ETX 제외 표기)

| 뜻 | 본문 |
|---|---|
| 진입 | `J0107E000000000270` |
| 구동 좌 +50 우 +50 | `J0207D+050+0500DCE` |
| 제자리 좌회전 좌 −30 우 +30 | `J0307D-030+0300E83` |
| 구동 +25 +25, 장애물 해제 요청 | `J0407D+025+0251637` |
| 정지 | `J0507S+000+0000DE8` |
| 나가기 | `J0607X000000000D69` |

### 4.5 `J` 응답 (DSP → 앱, 20바이트)

| 자리 | 길이 | 내용 |
|---|---|---|
| 0\~5 | 6 | STX `J` PAN MsgID(요청 값) 호기 |
| 6 | 1 | 상태: `R` 구동 가능 · `O` 장애물 해제 중 · `B` 장애물 감지 막힘 · `H` 안전 정지 · `N` 원격 아님(거부 포함) |
| 7 | 1 | 사유: `0` 없음 · `1` 주행/시퀀스 중 · `2` 모드 · `5` 링크 · `6` 안전 입력 · `7` 값 오류 · `8` 오류 코드 있음 · `9` 기타 (`mgmt.h MGMT_NG_*` 번호 + 8) |
| 8\~10 | 3 | 속도 0.1 m/min 000\~999 (두 바퀴 평균 절대값) |
| 11\~12 | 2 | 가이드 덩어리 시작 칸 01\~32, 00 = 선 없음 (`guide_out_t.s`) |
| 13\~14 | 2 | 가이드 덩어리 끝 칸 (`guide_out_t.e`) |
| 15 | 1 | 가이드 편차 부호 |
| 16\~17 | 2 | 가이드 편차 00\~99 (`D.guide_pos` 단위) |
| 18 | 1 | BCC |
| 19 | 1 | ETX |

검사 벡터

| 뜻 | 본문 |
|---|---|
| 구동 중 7.5 m/min, 칸 10\~12, +05 | `J0207R00751012+055` |
| 진입 수락, 칸 8\~9, 0 | `J0107R00000809+000` |
| 장애물 감지 막힘 | `J0407B00000809+003` |
| 진입 거부 (주행 중) | `J0107N10000000+00C` |

### 4.6 `M` 프레임 (가변 길이, `docs/04` 6절 부분 구현)

```
STX 'M' PAN MSG AGV(2) CMD(2) LEN(2) PAYLOAD(LEN×2) CRC16(4) ' ' BCC ETX
```

- LEN: 페이로드 바이트 수 16진 2자, 상한 0x20 (FT-24) → 프레임 최대 81바이트
- PAYLOAD: ASCII 16진 대문자, 2바이트 값은 상위 바이트 먼저, 부호 있는 값은 2의 보수
- CRC16: CCITT-FALSE(다항식 0x1021, 초기 0xFFFF), 범위 `M`\~PAYLOAD 끝, 16진 4자
- 응답: `CMD` 둘째 글자 소문자, MsgID 요청 값 그대로
- 거부 응답: `CMD` = `NG`, 페이로드 = 요청 CMD 2바이트(ASCII 코드) + 사유 1바이트
- CRC16 검사 벡터: `123456789` → `29B1`
- 세션 토큰: 생략 (FT-23)
- 호기 와일드카드 (FT-37): `ID` 만 AGV 자리 `**` 허용 (코어 `FRAME_MGMT_ANY_ID '*'`), 응답 AGV 자리 = 실제 호기. 다른 CMD 는 호기 엄격 일치 (`**` 무응답)
- 미정의 CMD · 페이로드 길이 틀림: `NG` 사유 7 (`MGMT_NG_ARG`)

검사 벡터 (호기 07, 계산 확인 완료)

| 뜻 | 본문 |
|---|---|
| `PR` 11번 1개 | `M0107PR020B01F5B6 F` |
| `Pr` 값 30 | `M0107Pr02001E200A 2` |
| `PW` 1번 = 50 | `M0207PW03010032A992 B` |
| `Pw` 정상, 저장값 50 | `M0207Pw03000032A43F 3` |
| `ID` 호기 와일드카드 (FT-37) | `M01**ID002CF8 2` |

명령 표 (1차 범위)

| CMD | 이름 | 요청 페이로드 | 응답 페이로드 | 허용 상태 |
|---|---|---|---|---|
| `ID` | 식별 | 없음 | 코어 버전 3 · 규격 버전 1 · 이미지 종류 1(0 현장, 1 개발) · `V_` 2 · 프로파일 1 · 가이드 칸 수 1 · 호기 1 | 항상 |
| `ST` | 상태 | 없음 | 4.7절 29바이트 | 항상 |
| `PG` | 묶음 메뉴 | 묶음 1(1\~5) · 숨김 포함 1 | 개수 1 · 번호 n | 항상 |
| `PI` | 항목 정보 | 번호 1 | 이름 3(ASCII) · 자릿수 1 · 하한 2 · 상한 2 · 기본값 2 · 지금 값 2 · 플래그 1(b0 읽기 전용, b1 자리별 한계) | 항상 |
| `PR` | 값 읽기 | 시작 번호 1 · 개수 1(≤ 15) | 값 n×2 | 항상 |
| `PW` | 값 쓰기 + 저장 | 번호 1 · 값 2 | 결과 1 · 저장된 값 2 | FT-33 |
| `IO` | 입출력 읽기 | 없음 | 입력 0\~31 4 · 앰프 과부하 1 · 출력 0\~31 4 · 멜로디 1 · 강제 마스크 4 · 확장 보드 1 | 항상 |
| `OF` | 출력 시험 | 출력 번호 1(0\~24, 0x40 멜로디) · 값 1 · 유지 1(100 ms 단위, ≤ 100) | 결과 1 | FT-39 |
| `OC` | 시험 해제 | 출력 번호 1(0xFF 전부) | 결과 1 | 항상 |
| `SW` | 스위치 | 1 시작 · 2 정지 · 3 오류 해제 | 결과 1 | 정지는 항상, 시작 · 해제는 4.9절 |
| `TA` | 튜닝 진입 | 없음 | 결과 1 | FT-41 |
| `TK` | 튜닝 키 | 키 값 1 (`KEY_*`, 0x40 START) | 결과 1 | 튜닝 중 |
| `TX` | 튜닝 표시 | 없음 | 글자 5(ASCII) · 점 비트 1 · 깜박임 비트 1 · `tune_state` 1 · `tune_menu` 2 | 튜닝 중 |
| `RB` | 재부팅 | 확인 값 0xA5 | 결과 1 | 정지 |

- `docs/05` 표와 다른 점: `PW` 가 바로 저장 (FT-11, FND `commit()` 과 같은 경로), `IR` · `OR` 를 `IO` 하나로 합침, `PG` · `PI` · `SW` · `TA` · `TK` · `TX` 추가, 토큰 없음
- 이름 · 자릿수 · 한계 · 기본값 · 묶음 순서의 출처 = 펌웨어(`ui_param_label()` · `param_limit()` · `s_menu[]`) → FND 와 자동 일치
- C2 구현 확정 (코어 `feat/aft-remote`)
  - `ID` 10바이트: 버전 = `version.h AGV_CORE_VER_MAJOR · MINOR · PATCH`, 규격 버전 = `MGMT_SPEC_VERSION` 1, 프로파일 = `seq_profile()`, 가이드 칸 수 = `D.guide_wide` 32 · 16 (첫 센서 응답 전 16)
  - `PG`: `ui_menu_group()`, FND 묶음 순서 그대로, 개발 이미지 `TST` 1 묶음 첫 칸 포함 (FT-35 숨김은 앱 몫), 숨김 3개는 숨김 포함 1 일 때만, 램프 91\~93 은 `LO` 켜짐일 때만
  - `PI`: 이름 있는 번호만 (램프 91\~93 = `G` · `R` · `Y`, 2자리, 0\~36, 기본값 0), 그 밖 `NG` 7. 읽기 전용 = FND 편집 불가 번호 (47\~49)
  - `PR`: 개수 1\~15, 시작 + 개수 ≤ 256, 이름 없는 번호는 0
  - `IO` 15바이트: 강제 마스크는 C3 전까지 0
  - 램프 항목 저장 위치: EEPROM 아님, KEEP 영역 `KEEP_LAMP_EXT0`\~ (`run.c keep_sync()`)
- 한글 이름 · 단위 · 편집기 종류 · 위험 표시 = 앱 `ParamCatalog` (FND 이름 키)

### 4.7 `ST` 상태 블록 (29바이트)

| 순서 | 길이 | 내용 | 출처 |
|---|---|---|---|
| 1 | 1 | 모드: 0 자동 · 1 수동 · 2 파라미터 · 3 원격 · 4 튜닝 · 5 IO 시험 | `D.ui_mode`, `tune_active()` |
| 2 | 1 | 플래그: b0 주행 · b1 정지 중 · b2 시퀀스 · b3 비상정지 · b4 장애물 전 · b5 장애물 후 · b6 STOP 스위치 · b7 공차 | `D.flag_run` 등 |
| 3 | 1 | 스텝 | `seq_is_active()` 이면 `seq_active_step()` (255 상한), 아니면 0. FND `RU` 표시와 같은 값 |
| 4 | 2 | 현재 속도 0.1 m/min | 실측 두 바퀴 평균 `(\|rpm_flt[0]\| + \|rpm_flt[1]\|) / 2 × one_rpm_meter × 10` (FND `DSM 2` 와 같은 출처) |
| 5 | 1 | 설정 속도 m/min | `param_active(P_SPEED_HIGH)` |
| 6 | 6 | 오류 3종 각 2 | `D.system_err` · `D.stop_err` · `D.action_err` |
| 7 | 2 | 스테이션 | 스테이션 큐 첫 칸 `acs_station_get(0)` (FND `DSM 7` 과 같은 출처), 큐 빔 = 0 |
| 8 | 2 | 태그 수 | 0 고정 (코어에 태그 수 세는 값 없음, FND `DSM 4` 는 최근 태그 번호 = 11번 첫 칸), 자리만 유지 |
| 9 | 3 | 배터리 0.1 V 2 · % 1 | `P_BAT_DV` · `P_BAT_PERCENT` |
| 10 | 2 | 정지 거리 cm | 정지 진행 중 남은 거리 `D.stop_pulses / one_length_pulse / 10` (FND `SL` 표시와 같은 출처), 정지 진행 아니면 0 |
| 11 | 8 | 최근 태그 4개 각 2 | `comm_tag_num(0..3)` |

- 응답 시점: 10 ms 틱 끝 (`sys.c scan_10ms()` 의 `mgmt_poll()`, `io_write()` 앞) → 매 틱 다시 계산하는 `D.action_err` 도 지금 값

### 4.8 조종 흐름

```
앱                                  DSP
탭 진입 ─ J I ───────────────────▶ 램프 깜박임 10 s
팝업 [시작] ─ J E ───────────────▶ 조건 검사 → UI_REMOTE, 응답 R / N+사유
100 ms 마다 J D(L, R, 플래그) ───▶ 목표 갱신, 데드맨 재시작, 응답 = 상태 · 속도 · 가이드
정지 버튼 ─ J S ×3 ──────────────▶ 목표 0, 감속 (FT-27)
닫기 ─ J S → J X ────────────────▶ 정지 확인 뒤 이전 모드 (FT-25)
```

- 섞는 식(앱 `JoyMixer`): 전후 v · 좌우 w ∈ [−1, 1], L = v + w, R = v − w, max(|L|, |R|) > 1 이면 같은 비율 축소, 속도 선택(25 · 50 · 100 %) 곱, 정수 % 반올림
- 스틱 중앙 불감대: 반지름 8 % (앱 상수)
- 버튼 모드: 전진 (+p, +p) · 후진 (−p, −p) · 좌회전 (−p, +p) · 우회전 (+p, −p), p = 속도 선택 값, 동작 방식 FT-32
- 송신 주기: 100 ms (FT-21), 응답 대기 100 ms, 응답 뒤 다음 주기까지 대기
- 지연 표시: `J` 왕복 시간 이동 평균 (목업 `38 ms`)
- BLE 연결 우선순위: 조종 화면 진입 시 `requestConnectionPriority(HIGH)`, 이탈 시 `BALANCED`

### 4.9 안전 설계

**진입 조건 (DSP 검사, 하나라도 어긋나면 `N` + 사유)**

| 조건 | 근거 |
|---|---|
| `P_COMM_LINK == 1` | `docs/05` 1절 링크 규칙 |
| 모드 FT-25 (자동 대기 또는 수동 정지) | `run_is_idle()`, `D.flag_run == 0`, `D.vin_out == 0` |
| 시퀀스 비활성, 자동 출발 대기 아님 | `seq_is_active()`, `run_wait_left()` |
| `system_err` · `stop_err` · `estop` 없음, STOP 스위치 안 눌림 | `D.system_err` 등 |
| 튜닝 · IO 시험 · 출력 시험 아님 | `tune_active()`, `s_io_test` |

**운전 중 기능별 허용 상태**

| 기능 | 허용 상태 | 앱 팝업 |
|---|---|---|
| 상태 · 파라미터 읽기 · IO 읽기 | 항상 (FND 파라미터 모드는 FT-45) | 없음 |
| 파라미터 쓰기 | FT-33 | 위험값만 (FT-34) |
| 출력 시험 | FT-39 | `시험` 스위치 켤 때 |
| 원격 진입 | 위 표 | 목업 02 |
| 장애물 해제 | 원격 중 | 목업 03b |
| 시작 | 자동 모드 대기, 오류 없음 | 있음 |
| 정지 | 항상 | 없음 |
| 오류 해제 | 정지 상태 | 있음 |
| 튜닝 진입 | FT-41 | 있음 |
| 재부팅 | 정지 상태 | 있음 |

**정지 우선순위 (위가 우선)**

1. 비상정지 · 범퍼 · 앰프 과부하 · 엔코더 고착: 기존 오류 경로 그대로, 원격 목표 무시, 상태 `H`
2. 본체 STOP 스위치: 정지 + 원격 종료
3. 앱 정지 (`J S`, `SW 2`): 어느 상태에서나 수락
4. 데드맨: 유효 `J D` 없이 300 ms(30틱) → 목표 0 (FT-07, FT-27)
5. 장애물 감지: 진행 방향 목표 0, 반대 방향 허용, 상태 `B`
6. 원격 구동 값

**데드맨 · 끊김**

- DSP: 마지막 유효 `J D` 뒤 30틱 → 목표 0, 장애물 해제 취소, 상태 유지 `UI_REMOTE`
- DSP: 무통신 FT-26 초과 → 원격 종료, 이전 모드 복귀
- 브리지: 끊김 감지에 의존 안 함 (BLE 감시 시간이 수 초 → DSP 데드맨이 먼저 동작)
- 앱: 응답 없음 2회 연속 → `끊김` 표시, 입력 잠금, 카드 흐림(목업 05), `다시 연결` 뒤 진입 팝업부터 다시
- 앱: 화면 이탈(`ON_PAUSE`) · 팝업 열림 · 손 뗌 → 즉시 목표 0 전송, 화면 이탈은 `J S` 뒤 송신 중지
- 앱: 조종 화면 화면 켜짐 유지, 세로 고정, 뒤로 가기 = 닫기 동작

**부호 반전**

- 방향 출력 = `D.amp_dir` 4종 → 바퀴 부호 조합이 바뀌면 두 바퀴 속도가 최저 속도 이하로 내려간 뒤 전환
- 가속 · 감속: 바퀴별 ACC · DCC 경사 (`square_acc()` 규칙 재사용), 틱당 변화 상한
- 제자리 회전: 두 바퀴 반대 구동 (`MOTION_CCW` · `MOTION_CW`), `jog_left_only` 경로 미사용 (FT-08)
- 상한: 100 % = `param_rpm(P_SPEED_JOG)`, 회전 상한 FT-30

**장애물 해제**

- 요청: `J D` 플래그 b0 를 매 프레임 유지 (앱 팝업 확인 뒤)
- 만료: DSP 가 첫 수락부터 FT-28 초 뒤 자동 복귀, 재사용은 b0 를 0 으로 내렸다 다시 올려야 함 → 앱 팝업 다시
- 취소: 데드맨 · `S` · `X` · STOP 스위치 · 오류 · 모드 변경
- 해제 중: 속도 상한 FT-29, 상태 `O`, 앱 상단 띠 `장애물 해제 중` + 테두리 경고색(목업 03)
- 범위: 장애물 센서만, 범퍼 · 비상정지는 해제 불가
- 센서 미사용(OBS 해당 자리 0): 앱 칩 `센서 미사용`, 해제 버튼 비활성

**프레임 무결성 · 출처**

- `J`: BCC + CRC-8 + 자리 검사, 실패 시 폐기(응답 없음) → 데드맨이 처리
- `M`: BCC + CRC16
- 브리지: `agv` 는 BLE · USB 전용, 서버발 `J` 차단 (FT-22, BR-12), 굽기 중 거부

**표시**

- 원격 중: FND `rE`, 황색 램프 점멸 (`docs/05` 5절 제안 항목, FT-49)
- 원격 중 ACS 정지(`W C0`) 는 원격 주행에 영향 없음, 사람 조작 우선 (FT-54). 원격 중 교차로 IN · OUT 태그는 ACS 에 보고하지 않음 (FT-53, 실차 V2 에서 확인)
- 느린 링크(왕복 200 ms 이상)는 경고색만, 목표 0 강제 안 함 (FT-51). 서버(UDP)발 `M` `TA` · `TK` 는 브리지 차단 (FT-52)
- 식별(`J I`): 램프 깜박임 10 s, 모드 변화 없음

### 4.10 화면 (문구는 단어만)

| 화면 | 구성 | 문구 |
|---|---|---|
| 상태 (목업 20 · 21) | 상태 카드 · 값 타일 6 · 태그 이력 · 하단 버튼 2 | `자동` `수동` `원격` `주행` `정지` `대기` `오류 257` `스텝` `설정속도` `스테이션` `태그 수` `배터리` `정지거리` `태그 이력` `시작` `정지` `오류 해제` |
| 조종 (목업 01\~07) | 위 카드(장애물 칩 · 속도 · 가이드 막대) · 속도 선택 · `스틱`\|`버튼` · 패드 · 하단 버튼 2 | `원격` `장애물 켬` `장애물 해제` `장애물 감지` `센서 미사용` `가이드` `속도` `25%` `50%` `100%` `JSP 30` `스틱` `버튼` `정지` `장애물 해제 중` `연결 끊김` `다시 연결` `끊김` |
| IO (목업 08 · 09) | `입력`\|`출력` · 기본(이름) · 확장(번호 1\~16) · 출력 탭 `시험` 스위치 | `입력` `출력` `기본` `확장` `시험` + 이름 표(아래) |
| 파라미터 (목업 10\~13) | 묶음 5 탭 · 항목 줄(이름 · 한글 이름 · 값 · 단위) · 편집 시트 | `속도` `주행` `차량` `통신` `정보` `기본 30` `지금 45` `취소` `저장` `전방` `후방` `미사용` `사용` `자동출발` `2초`\~`5초` |
| 튜닝 | FT-40 | `튜닝` + FND 5글자 그대로 |

- 위 카드: 장애물 상태 · 속도 · 가이드 막대만 (FT-09), 차량 모형 · 태그 · L/R 값 없음
- 확인 팝업 (`ConfirmDialog`, 위험은 `danger = true`)

| 동작 | 제목 | 본문 | 버튼 |
|---|---|---|---|
| 원격 진입 | `07호` | `램프 깜박임 확인` | `취소` `시작` |
| 장애물 해제 | `장애물 해제` | `센서 정지 안 함` | `취소` `해제` |
| 시작 | `07호 시작` | `자동 주행` | `취소` `시작` |
| 오류 해제 | `오류 해제` | `오류 257` | `취소` `해제` |
| 위험 파라미터 | `호기번호 변경` | `7 → 8` | `취소` `변경` |
| 출력 시험 | `출력 시험` | `출력 직접 구동` | `취소` `시험` |
| 튜닝 진입 | `튜닝` | `차량 주행` | `취소` `진입` |
| 재부팅 | `재부팅` | `07호` | `취소` `재부팅` |

- IO 기본 이름 (코어 정의 그대로, 번호 = IO 시험 번호)

| 입력 번호 | 이름 | 논리 ID | 출력 번호 | 이름 | 논리 ID |
|---|---|---|---|---|---|
| 1 | 시작 | `IN_START_SW` | 8 | 램프 녹 | `OUT_LAMP_G` |
| 2 | 정지 | `IN_STOP_SW` | 7 | 램프 황 | `OUT_LAMP_Y` |
| 10 | 원격 시작 | `IN_REMOTE_START` | 6 | 램프 적 | `OUT_LAMP_R` |
| 11 | 원격 정지 | `IN_REMOTE_STOP` | 9 | 부저 | `OUT_BUZZER` |
| 3 | 비상정지 | `IN_ESTOP` | 1 | 전후진 | `OUT_AGV_BACK` |
| 4 · 5 | 범퍼 1 · 2 | `IN_BUMPER_1 · 2` | 2 · 3 | IF 1 · 2 | `OUT_IF_1 · 2` |
| 8 · 9 | 장애물 전 · 후 | `IN_OBS_F · B` | 10 | 멜로디 | `hal_sound` |
| 6 · 7 | 태그 L · R | `IN_TAG_L · R` | | | |
| 13\~16 · 12 | IF 1\~4 · IF 5 | `IN_IF_1..5` | | | |
| (번호 없음) | 과부하 L · R | `IN_AMP_L/R_OVERLOAD` | | | |

- 파라미터 편집기 종류: 숫자(− · + · 슬라이더, 목업 11) · 자리별(전방/후방 선택, 목업 12 · 12b) · 켬/끔(자릿수 0) · 읽기 전용(VT · CR · V_)
- 자리별 값: 십의 자리 전방, 일의 자리 후방 (FT-12)
- 줄 앞 점 = 기본값과 다름, 경고 삼각형 = 위험 항목 (목업 10 · 13 해석)
- 목업 12b 아래 줄(`2초~5초 = 해제 뒤 자동출발`): FT-47
- 폴링 주기: FT-44, 통신 파라미터 변경: FT-38, 확장 IO 이름: FT-48

---

## 5. 단계

### 5.1 단계 목록과 의존

| 단계 | 저장소 | 내용 | 선행 | 병렬 |
|---|---|---|---|---|
| P0 | 전체 | 결정 확정, 브리지 정식 클론, 규격 고정 | 없음 | — |
| C1 | 코어 | 프레임 계층: `J` 수신 · 응답, `M` 코덱, CRC | P0 | B1 · F1 과 병렬 |
| C2 | 코어 | 관리 읽기: `ID ST PG PI PR IO` | C1 | F3\~F5 와 병렬 |
| C3 | 코어 | 관리 쓰기: `PW SW OF OC RB` | C2 | C4 와 병렬 |
| C4 | 코어 | 원격 조종: 상태기계 · 바퀴 지령 · 안전 | C1 | C3 와 병렬 |
| C5 | 코어 | 튜닝 원격: `TA TK TX` | C3 | — |
| C6 | 코어 | 독립 검토, 문서, 버전, 배포 묶음 | C2\~C5 | — |
| A1 | DSP 앱 | 코어 묶음 갱신, 사이트 영향 확인, 빌드 | C6 | — |
| A2 | DSP 앱 | 시험 이미지 회차 | A1 | — |
| B1 | 브리지 | BR-11 `agv` 통과 명령 | P0 | C1 · F1 과 병렬 |
| B2 | 브리지 | BR-12 서버발 차단, BR-13 지연, BR-14 버전 표시 | B1 | — |
| F1 | AFT | `:core` 코덱 · 믹서 · 링크 | P0 | C1 · B1 과 병렬 |
| F2 | AFT | 가짜 메인보드 (`FakeAgv`) | F1 | — |
| F3 | AFT | 상태 화면, 시작 · 정지 · 오류 해제 | F2 | F4 · F5 · F6 과 병렬 |
| F4 | AFT | 파라미터 화면 | F2 | F3 · F5 · F6 과 병렬 |
| F5 | AFT | IO 화면 | F2 | F3 · F4 · F6 과 병렬 |
| F6 | AFT | 조종 화면 | F2 | F3 · F4 · F5 와 병렬 |
| F7 | AFT | 튜닝 화면 | F2, FT-40 | — |
| F8 | AFT | 통합: 내비게이션 · 버전 감지 · 문서 · 릴리스 | F3\~F7 | — |
| V1 | 실물 | 벤치 시험 (바퀴 띄움) | A2 · B2 · F8 | — |
| V2 | 실물 | 실차 시험 | V1 | — |

- 병렬 묶음: {C1, B1, F1} → {C2·C3·C5 줄, C4 줄, F2→F3·F4·F5·F6}
- 화면 단계(F3\~F7)는 `FakeAgv` 만으로 완료 가능 → 펌웨어 완성 대기 없음
- 공유 파일 충돌 주의: F3\~F6 병렬 시 `AppRoot.kt` · `Destinations.kt` · `Tokens.kt` 는 F8 에서만 수정, 각 화면은 자기 폴더만

### 5.2 하위 에이전트 배정

| 단계 | 구현 모델 · effort | 검토 |
|---|---|---|
| P0 | Sonnet medium | — |
| C1 | Opus high (ISR 문맥 파서) | Fable high (C6 에서 묶어 수행) |
| C2 | Sonnet medium | — |
| C3 | Opus high (`SW` · `OF` 가 주행 · 출력에 영향) | Fable high |
| C4 | Opus xhigh | Fable high (독립, 구현 에이전트 결론 미전달) |
| C5 | Opus xhigh | Fable high |
| C6 | Sonnet medium (문서 · 버전 · 묶음) | — |
| A1 · A2 | Sonnet medium | — |
| B1 | Opus high | Fable high (B2 뒤) |
| B2 | Sonnet medium | — |
| F1 | Sonnet medium | — |
| F2 | Sonnet medium | — |
| F3 · F4 · F5 | Sonnet medium | — |
| F6 | Sonnet medium (UI) + Opus high (`DriveSession` 루프) | Fable high (`DriveSession` 만) |
| F7 | Sonnet medium | — |
| F8 | Sonnet medium | — |
| 단순 문서 손질 · 커밋 | Haiku low | — |

---

### P0: 준비

**Repo:** 전체

- [ ] `docs/FIELD_TOOL_DECISIONS.md` 대기 항목 확정 (구현 차단 항목: FT-21\~FT-34, FT-39, FT-41, FT-42, FT-46)
- [ ] 브리지 정식 클론: `C:\Users\ioi\src\AGV_Wifi_Bridge` (AFT `CLAUDE.md` 의 `../AGV_Wifi_Bridge`)
- [ ] `docs/BRIDGE_CHANGE_REQUESTS.md` 에 BR-11\~BR-14 추가 (7절 초안)
- [ ] 4.4\~4.6절 검사 벡터를 세 저장소 시험 자료로 복사 (같은 문자열)

**완료 기준:** 차단 결정 전부 `확정`, BR 항목 문서화, 브리지 클론 빌드 가능 상태

---

### C1: 코어 프레임 계층

**Repo:** `AGV_DCU_Core`

**Files:**
- Modify: `include/agv/frame.h`, `src/frame.c`, `src/sys/comm.c`
- Test: `tests/test_frame.c`

**Interfaces:**
- `frame.c judge()`: 20바이트 종류 목록에 `J` 추가, `fields_ok()` 에 `J` 자리 검사 (부호 · 크기 ≤ 100 · 부명령 · 플래그)
- `uint16_t frame_crc8(const uint16_t *p, uint16_t n)`, `uint16_t frame_crc16(const uint16_t *p, uint16_t n)`
- `M` 수신: `frame_feed()` 에서 자리 1 이 `M` 이면 별도 버퍼(81워드)로 적재, 길이 = LEN 에서 계산, 초과 · CRC 불일치 폐기
- `frame_ev_t` 에 `FRAME_EV_MGMT` 추가, `const uint16_t *frame_mgmt(uint16_t *len)`
- `void frame_build_j(uint16_t *buf, uint16_t msgid, uint16_t state, uint16_t reason, int16_t speed10, uint16_t s, uint16_t e, int16_t pos)`
- `uint16_t frame_build_m(uint16_t *buf, uint16_t msgid, uint16_t c0, uint16_t c1, const uint16_t *payload, uint16_t nbytes)`
- `comm.c comm_poll()`: `case 'J': remote_handle(b)`, `M` → `mgmt_handle(frame, len)` (C2 · C4 전까지 빈 처리기)
- `comm_rx_byte()`: `UI_PARAM` 중 처리 FT-45

**작업:**
- [ ] 실패 시험 먼저: 4.4\~4.6절 벡터 수신 → `FRAME_EV_OK` / `FRAME_EV_MGMT`
- [ ] 음성 시험: CRC-8 한 글자 변조, 크기 101, 부호 `*`, `M` LEN 0x21, `M` CRC16 변조, STX 중간 삽입
- [ ] 기존 20 · 12바이트 시험 무변화 확인
- [ ] RAM 증가량 기록 (`M` 버퍼 81워드 + 큐)

**시험:** `powershell -File tests/run_host.ps1`

**완료 기준:** 새 벡터 전부 통과, 음성 시험 전부 폐기, 기존 시험 전부 통과, C28x 빌드(`tools/build_target.ps1`) 성공

---

### C2: 코어 관리 읽기

**Repo:** `AGV_DCU_Core`

**Files:**
- Create: `src/sys/mgmt.c`, `tests/test_mgmt.c`
- Modify: `include/agv/mgmt.h`, `include/agv/param.h`, `src/param.c`, `include/agv/ui.h`, `src/sys/ui.c`, `src/sys/sys.c`, `tests/run_host.ps1`

**Interfaces:**
- `mgmt_handle()`: `ID ST PG PI PR IO` 처리, 미정의 CMD → `NG` 사유 7
- `int16_t param_default_value(uint16_t idx)` (`s_defaults[]` · `s_extra[].def` 접근)
- `uint16_t ui_menu_group(uint16_t group, uint16_t hidden, uint16_t *out, uint16_t cap)` (`s_menu[]` · `s_group_end[]` · `menu_visible()` 재사용)
- `PI`: `ui_param_label()` + `param_limit()` + `param_default_value()` + `param_get()`
- `IO`: `io_in_mask()` · 앰프 과부하 2비트 · `io_out_mask()` · `agv_drive.sound_on` · 강제 마스크(C3 전 0) · `io_test_ext_board()`
- `sys.c scan_10ms()`: `mgmt_poll()` 호출 자리 추가 (`comm_poll()` 뒤)

**작업:**
- [ ] 실패 시험 먼저: 호스트에서 `host.sci[0].rx` 에 요청 주입 → 틱 → `host.sci[0].tx` 응답 비교
- [ ] `PG` 결과가 `s_menu[]` 묶음과 같은지, 메뉴 제외 8개 미포함 확인 (FT-11)
- [ ] `PI` 이름 · 자릿수가 `s_view[]` 와 같은지 전 번호 순회 시험
- [ ] 램프 항목(91\~93, `ui_lamp_ext()`) 처리
- [ ] `ST` 필드 출처 확정 (4.7절 미확인 3건)

**완료 기준:** 읽기 명령 6종 호스트 시험 통과, 주행 코드 변경 0줄, C28x 빌드 성공

---

### C3: 코어 관리 쓰기

**Repo:** `AGV_DCU_Core`

**Files:**
- Modify: `src/sys/mgmt.c`, `src/sys/io.c`, `include/agv/io.h`, `src/sys/run.c`, `include/agv/run.h`, `tests/test_mgmt.c`

**Interfaces:**
- `PW`: 상태 검사(FT-33) → `param_set()` → 응답에 되읽은 값, `P_PARA_INIT` 값 77 = `param_default()` + `seq_pick_profile()` (`ui.c init_defaults()` 와 같은 처리), `P_TURN_FORBACK` 후처리(`commit()` 과 동일)
- `SW`: `void run_remote_switch(uint16_t which)` → `start_input()` · `stop_on` · 리셋 요청에 OR, 5틱 유지 뒤 해제 (놓는 순간 에지 재현)
- `OF` · `OC`: `io_force()` · `io_force_clear()` 구현 (강제 마스크 · 값 · 남은 틱, `io_write()` 에서 덮어쓰기), 대상 ID 0\~24 + 멜로디, 앰프 출력 거부
- 출력 시험 중 시작 금지 플래그 (FT-39)
- `RB`: 정지 확인 → 워치독 리셋
- 모든 쓰기: `log_event()` 기록, `P_COMM_LINK != 1` 이면 `NG` 사유 5

**작업:**
- [ ] 실패 시험 먼저: `PW` 정상 · 한계 밖(`NG` 4) · 주행 중(`NG` 1), 자리별 한계(BPS 56 거부, 55 수락)
- [ ] `SW 1` → `start_run()` 진입 확인, `SW 2` → `stop_switch()` 경로, `SW 3` → 오류 해제
- [ ] `OF` 유지 시간 만료 자동 해제, `OC` 전부 해제, 화면 이탈 대비 무통신 해제 (FT-39)
- [ ] `SW 2` 는 모든 모드 · 링크에서 수락

**완료 기준:** 쓰기 명령 호스트 시험 통과, 시작 · 정지 경로가 물리 스위치와 같은 함수 통과, Fable 검토 지적 0건(차단 등급)

---

### C4: 코어 원격 조종

**Repo:** `AGV_DCU_Core`

**Files:**
- Create: `include/agv/remote.h`, `src/sys/remote.c`, `tests/test_remote.c`
- Modify: `src/motor.c`, `include/agv/drive.h`, `src/sys/run.c`, `src/sys/ui.c`, `src/sys/sys.c`, `src/sys/comm.c`, `tests/run_host.ps1`

**Interfaces:**
- `void remote_reset(void)`, `void remote_handle(const uint16_t *frame)`, `void remote_tick(void)`(10 ms, `motor_run()` 앞), `int remote_active(void)`
- 상태: `REMOTE_OFF → REMOTE_ON(목표 L·R) → REMOTE_OFF`, 식별 타이머 별도
- 바퀴 지령: `drive.h` 에 `RUN_REMOTE` 추가, `motor.c motor_run()` 분기 (`jog_wheel_cmd()` 옆), 기존 속도 루프 · DAC 경로 재사용, 새 제어기 금지
- 목표 rpm = `param_rpm(P_SPEED_JOG)` × % ÷ 100, 바퀴별 경사 = `square_acc()` 규칙
- 방향 전환: 목표 부호 조합 → `amp_dir`, 현재 조합과 다르면 두 바퀴 목표 0 → 최저 속도 이하 확인 → 전환
- 데드맨: `REMOTE_DEADMAN_TICKS 30`
- 장애물: `D.obs_f` · `D.obs_b` + `P.for_obs` · `P.back_obs`, 해제 타이머 FT-28, 상한 FT-29, 회전 중 처리 FT-31
- 범퍼: `bumper_check()` 가 `D.vin_out > 0` 조건 → 원격 중 `D.vin_out` 갱신 유지
- `ui.c`: `key_mode()` 원격 중 무시, FND `rE`, 램프 황색 점멸(`lamp_update()`), 식별 깜박임
- `run.c input_filter()`: STOP 스위치 → `remote_reset()` 포함

**작업:**
- [ ] 실패 시험 먼저 (호스트, 틱 단위)
  - [ ] 진입 조건 표 각 줄 → `N` + 사유
  - [ ] `D +100 +100` → 경사 따라 증가, 상한 = JSP rpm
  - [ ] `D` 중단 30틱 → 목표 0, 31틱째부터 감속
  - [ ] `+50 +50` → `-50 -50`: `amp_dir` 전환이 두 바퀴 0 뒤 1회
  - [ ] `-30 +30`: `MOTION_CCW`, 두 바퀴 지령 동시 (한쪽 0 아님)
  - [ ] 전방 장애물 입력 → 전진 목표 0 · 상태 `B`, 후진 허용
  - [ ] 해제 플래그 → 상태 `O` · 상한 적용, 만료 뒤 `B` 복귀, b0 유지 상태에서 재해제 안 됨
  - [ ] 비상정지 · 범퍼 · STOP → 상태 `H` 또는 종료, 해제 플래그 무효
  - [ ] 크기 101 · CRC 불일치 프레임 → 무응답, 데드맨 진행
  - [ ] 무통신 FT-26 → 이전 모드 복귀
- [ ] `motor.c` 변경 최소화, 자동 주행(`RUN_DRIVE`) 경로 무변화 (기존 `test_motor.c` · `test_stop.c` · `test_steer.c` 전부 통과)
- [ ] 주행 기록기(`steerlog` · `curvelog`) 영향 확인

**시험:** `tests/run_host.ps1` + C28x 빌드

**완료 기준:** `test_remote.c` 전부 통과, 기존 시험 무변화, Fable 독립 검토 차단 지적 0건, 2장 Review Focus 1\~5 대응 시험 존재

---

### C5: 코어 튜닝 원격

**Repo:** `AGV_DCU_Core`

**Files:**
- Modify: `src/sys/mgmt.c`, `src/sys/tune.c`, `include/agv/tune.h`, `src/sys/ui.c`, `tests/test_mgmt.c`

**Interfaces:**
- `TA`: 조건(FT-41) 검사 → `tune_arm()` 런타임 호출 가능 여부 확인 뒤 연결 (현행은 전원 투입 전용)
- `TK`: `tune_active()` 일 때만 `tune_key(key)`, START 는 `run_remote_switch(1)`
- `TX`: `tune_text()` · `tune_flick()` · `tune_state()` · `tune_menu()`
- 종료: `RB` (FND 는 전원 재투입)
- 끊김 처리: FT-41

**작업:**
- [ ] `tune_arm()` 이 전제하는 부팅 상태 조사 (`sys.c scan_10ms()` 전원 투입 분기, `tune_load()`)
- [ ] 호스트 시험: `TA` → `TX` 가 `t1` 표시, `TK` 로 메뉴 이동, 값 편집, FND 키 경로와 같은 결과
- [ ] 현장 이미지(`AGV_DEV_TESTS 0`)에서 t3 없음 확인

**완료 기준:** 호스트 시험 통과, FND 키 조작과 `TK` 조작의 `tune_text()` 결과 동일, Fable 검토 차단 지적 0건

---

### C6: 코어 검토 · 문서 · 배포

**Repo:** `AGV_DCU_Core`

**Files:**
- Modify: `docs/04_통신_계층.md`(`J` 규격, `M` 길이 상한), `docs/05_게이트웨이_기능.md`(명령 표 갱신), `CHANGELOG.md`, `include/agv/version.h`

**작업:**
- [ ] Fable high 독립 검토: C1 · C3 · C4 · C5 diff 만 전달, 구현 에이전트 결론 미전달
- [ ] 문서에 사이트 이름 · 레거시 내용 없음 확인
- [ ] 플래시 · RAM 사용량 기록 (현장 · 개발 이미지)
- [ ] `tools/make_dist.ps1` 배포 묶음, 태그

**완료 기준:** 검토 차단 지적 0건, 두 이미지 링크 성공, 배포 묶음 해시 생성

---

### A1: DSP 앱 코어 반영

**Repo:** `AGV_DCU_App`

**Files:**
- Modify: `core/`(묶음 교체, `tools/update_core.ps1`), `core/VERSION`, 시험 대상 사이트 `site/T143_*/`
- Test: `tools/check.ps1`

**작업:**
- [ ] 묶음 해시 확인 (`MANIFEST.sha256`)
- [ ] 사이트 수동 표 영향: `manual.c` `mode_ok[MAN_K_IDLE]` 가 원격 중 참인지, 수동 표 출력이 원격 구동과 겹치는지 확인
- [ ] 사이트 `site_manual()` · `run_remote_pause()` 와 `UI_REMOTE` 충돌 확인
- [ ] 리프트 · 벨트 출력: 출력 시험이 레거시 출력 조합 표와 충돌하는지 확인 (개별 강제 허용 범위)
- [ ] `tools/check.ps1` (레거시 대조 · 흐름 시험 · C28x 빌드), `-Field` 포함

**완료 기준:** `check.ps1` 통과, 현장 · 개발 이미지 링크 성공, 플래시 여유 수치 기록

---

### A2: 시험 이미지

**Repo:** `AGV_DCU_App`

- [ ] 회차 이미지 `release/<사이트>/agv_143_nn.out` · `.map`, 이전 회차 삭제
- [ ] README 회차 절 갱신 (모의 검증만 / 실차 확인 전 표기)

**완료 기준:** 회차 이미지와 `.map` 존재, 코어 버전 표기 일치

---

### B1: 브리지 `agv` 통과 명령 (BR-11)

**Repo:** `AGV_Wifi_Bridge` (FT-46 승인 뒤)

**Files:**
- Create: `main/agv_pass.c`, `main/agv_pass.h`
- Modify: `main/cmd.c`, `main/cmd.h`, `main/console_cmd.c`, `main/main.c`, `main/CMakeLists.txt`
- Test: `tests/bridge_util/test_cmd.c`, `tests/bridge_util/Makefile`

**Interfaces:**
- `size_t agv_pass_exec(const char *body, char *out, size_t cap)`: 검사 → STX · ETX 부착 → `uart_bridge_send_main()` → 응답 대기 → `R …` / `E …`
- `bool agv_pass_observe(const uint8_t *frame, size_t len)`: `on_main_frame()` 에서 호출, `J` · `M` 이면 true (서버 전달 제외), 대기 중 짝이면 세마포어
- `cmd_exec()`: `agv` 분기, `src != CMD_SRC_LOCAL` → `E local_only`
- 거부: `dsp_ota_busy()` · `dsp_ota_staging()` · `uart_bridge_raw_active()` → `E busy`
- 순수 검사 함수는 `bridge_util.h` 에 (호스트 시험 대상)

**작업:**
- [ ] 실패 시험 먼저: 종류 `E` → `E type`, J 17 · M 14 · 80 → `E len`, UDP → `E local_only`
- [ ] 응답 짝: 종류 + MsgID 일치만 수락, 늦은 응답 폐기
- [ ] `help` 출력에 `agv` 추가 (앱 기능 감지용)

**완료 기준:** 호스트 시험 통과, `idf.py build` 성공, 기존 `dsp pkg` · `cfg` · `stat` 시험 무변화

---

### B2: 브리지 보강 (BR-12 · BR-13 · BR-14)

**Repo:** `AGV_Wifi_Bridge`

**Files:**
- Modify: `main/net_bridge.c`(`BR_T_MAIN_DOWN` 필터), `main/setup_ble.c`(연결 간격), `CMakeLists.txt`(버전 0.10.0)

**작업:**
- [ ] BR-12: 서버 하향 프레임 종류 `J` 폐기 + 카운터 (`M` 범위 FT-22)
- [ ] BR-13: `agv J` 처리 지연 측정 (BLE 수신 → UART 송신), 필요 시 조종 중 연결 간격 요청
- [ ] BR-14: 버전 0.10.0, `stat json` 에 통과 통계(송신 · 응답 · 시간 초과)

**완료 기준:** 서버발 `J` 가 UART 로 안 나감(호스트 시험), 지연 측정값 기록, Fable 검토 차단 지적 0건

---

### F1: AFT `:core` 코덱 · 믹서 · 링크

**Repo:** `AGV_CFG_Manager`

**Files:**
- Create: `core/src/main/kotlin/kr/agv/cfgmanager/core/agv/AgvFrame.kt`, `JoyProtocol.kt`, `JoyMixer.kt`, `MgmtProtocol.kt`, `AgvLink.kt`, `ParamCatalog.kt`, `DigitParam.kt`, `AgvErrors.kt`, `IoLayout.kt`
- Modify: `core/.../bridge/BridgeCommands.kt`(`agv(body)`), `core/.../bridge/ResponseAssembler.kt`(`"agv" -> SingleLine`)
- Test: `core/src/test/kotlin/kr/agv/cfgmanager/core/agv/*Test.kt`

**Interfaces:**
- `AgvFrame.bcc(text)`, `crc8(text)`, `crc16(text)`, `nextMsgId()`
- `JoyCommand(sub, left, right, flags)` → `encode(agvId, msgId): String`, `JoyReply.parse(body): JoyReply?`
- `JoyMixer.stick(x, y, speedPercent): Pair<Int, Int>`, `JoyMixer.button(kind, speedPercent)`
- `MgmtRequest` · `MgmtReply` 봉인 계층 (명령별 데이터 클래스), `MgmtCodec.encode/decode`
- `AgvLink(channel)`: `suspend fun joy(cmd): JoyResult`, `suspend fun mgmt(req): MgmtResult` (`R` · `E` 줄 해석, 시간 초과 · 미지원 구분)
- `ParamCatalog`: FND 이름 → 한글 이름 · 단위 · 편집기 종류 · 위험 여부
- `DigitParam`: 값 ↔ (전방, 후방), OBS · BPS 선택지

**작업:**
- [ ] 실패 시험 먼저: 4.4\~4.6절 벡터 인코드 · 디코드 왕복
- [ ] 믹서: 정면 · 대각 · 제자리 · 축소 · 불감대 · 반올림, 버튼 4종
- [ ] `DigitParam`: OBS 0\~2 · BPS 0\~5, 55 초과 거부
- [ ] 미지원 브리지 응답(`unknown command 'agv'`) → `Unsupported`

**시험:** `./gradlew :core:test`

**완료 기준:** 벡터 전부 통과, 새 경고 0

---

### F2: AFT 가짜 메인보드

**Repo:** `AGV_CFG_Manager`

**Files:**
- Create: `core/src/main/kotlin/kr/agv/cfgmanager/core/fake/FakeAgv.kt`
- Modify: `core/.../fake/FakeDevice.kt`(`"agv"` 분기, `help` 문구), `app/.../session/FakeBoards.kt`
- Test: `core/src/test/kotlin/kr/agv/cfgmanager/core/fake/FakeAgvTest.kt`

**Interfaces:**
- `FakeAgv(clock: () -> Long)`: 파라미터 표(이름 · 한계 · 기본값 · 묶음, 코어 `s_view[]` · `s_limit[]` · `s_menu[]` 사본), IO 마스크, `J` 상태기계(진입 조건 · 데드맨 · 장애물 · 해제 만료), 오류 주입
- 주입 손잡이: `obstacleFront`, `estop`, `running`, `errorCode`, `agvSupported = false`(구버전), `dropReply`

**작업:**
- [ ] `FakeAgv` 동작을 C4 시험 목록과 같은 항목으로 시험 (데드맨 · 부호 반전 제외 가능, 상태 응답은 동일)
- [ ] 디버그 "가짜 브리지" 목록에 메인보드 있는 보드 · 없는 보드 · 구버전 브리지 추가

**완료 기준:** 가짜 채널로 `J` · `M` 전 명령 왕복, 디버그 빌드에서 화면 진입 가능

---

### F3: AFT 상태 화면

**Files:**
- Create: `app/.../agv/AgvController.kt`, `app/.../ui/vehicle/VehicleScreen.kt`, `VehicleViewModel.kt`, `VehicleModel.kt`
- Modify: `app/.../AppContainer.kt`
- Test: `app/src/test/kotlin/kr/agv/cfgmanager/ui/vehicle/VehicleModelTest.kt`

**구성:**
- `AgvController`: 앱 수명 범위, `ST` 1 s 폴링(화면 표시 중만), `BridgeSession.withExclusive` 미사용 구간은 세션 뮤텍스 경유
- 상태 카드: `StatePanel` 계열 색(정상 `status.ok`, 오류 `status.alarm`), 값 타일 6
- 하단: `PrimaryActionRow` [`시작` | `정지`], 오류 시 [`오류 해제` | `정지`], 같은 크기, 정지 = `ActionStyle` 위험색
- 팝업: 시작 · 오류 해제 (4.10절)
- 태그 이력 시각: FT-43

**완료 기준:** 가짜 장치로 주행 · 오류 화면이 목업 20 · 21 구성과 일치, 모델 시험 통과

---

### F4: AFT 파라미터 화면

**Files:**
- Create: `app/.../ui/param/ParamScreen.kt`, `ParamEditSheet.kt`, `ParamViewModel.kt`, `ParamModel.kt`
- Test: `app/src/test/kotlin/kr/agv/cfgmanager/ui/param/ParamModelTest.kt`

**구성:**
- 묶음 탭 5: `SegmentedControl`
- 읽기: `PG` → 번호별 `PI`(브리지 주소 + 코어 버전 키로 메모리 보관) → 갱신은 `PR`
- 줄: FND 이름(고정폭) · 한글 이름 · 값 · 단위, 점(기본값과 다름), 삼각형(위험)
- 편집 시트: 숫자 / 자리별 / 켬끔, `기본 n` · `지금 n` 칩, [`취소` | `저장`]
- 저장: 항목 하나 `PW` → 되읽은 값 반영, 실패 시 `WarningLine` 단어(`한계 밖` · `주행 중` · `응답 없음`)
- 위험 항목: 저장 전 `ConfirmDialog(danger = true)` (FT-34)
- 숨김 · TST: FT-35, 내려받기 아이콘: FT-36, 호기 변경 후속: FT-37

**완료 기준:** 가짜 장치로 묶음 5개 표시, 메뉴 제외 8개 미표시, OBS · BPS 편집이 목업 12 · 12b 와 일치, 모델 시험 통과

---

### F5: AFT IO 화면

**Files:**
- Create: `app/.../ui/io/IoScreen.kt`, `IoViewModel.kt`, `IoModel.kt`
- Test: `app/src/test/kotlin/kr/agv/cfgmanager/ui/io/IoModelTest.kt`

**구성:**
- 탭: `입력` | `출력`, 각 탭 `기본`(이름) + `확장`(번호 1\~16)
- 폴링: `IO` 200 ms (화면 표시 중만)
- 입력 켜짐 = `status.ok` 색, 출력 켜짐 = 강조색 (목업 08 · 09)
- 확장 보드 없음: `확장` 구역 흐림
- 출력 `시험` 스위치: 켤 때 팝업, 켠 뒤 칸 탭 = `OF` 토글(유지 시간 갱신 1 s 주기), 끄기 · 화면 이탈 = `OC` 전부
- 허용 조건 미충족: 스위치 비활성 + `WarningLine` 단어(`주행 중`)

**완료 기준:** 가짜 장치 입력 변화 200 ms 안 반영, 화면 이탈 시 `OC` 송신 시험 통과

---

### F6: AFT 조종 화면

**Files:**
- Create: `core/.../agv/DriveSession.kt`, `app/.../ui/drive/DriveScreen.kt`, `JoystickPad.kt`, `ButtonPad.kt`, `GuideBar.kt`, `DriveViewModel.kt`
- Modify: `app/.../ui/theme/Tokens.kt`(조이스틱 지름 · 패드 버튼 · 가이드 칸 크기)
- Test: `core/src/test/kotlin/kr/agv/cfgmanager/core/agv/DriveSessionTest.kt`

**Interfaces:**
- `DriveSession(link, clock)`: `identify()`, `enter()`, `setTarget(left, right)`, `requestObstacleOff(on)`, `stop()`, `exit()`, `state: StateFlow<DriveUi>`
- 루프: `withExclusive` 안에서 100 ms 주기, 목표 변화 없으면 같은 값 재송신(데드맨 유지), 응답 없음 2회 → `Lost`
- `stop()`: 진행 중 주기와 무관하게 다음 송신을 `S` 로 교체, 3회

**구성:**
- 전체 화면(하단 탭 숨김), 왼쪽 위 닫기, 오른쪽 위 지연 칩(`SignalBars` 재사용)
- 하단: `PrimaryActionRow` [`장애물 해제` | `정지`], 정지 = 위험색, 높이 `AgvSizes.PrimaryAction`
- 스틱: `pointerInput` 끌기, 놓으면 중앙, 다중 터치 무시
- 버튼: 누르는 동안만 (FT-32), 동시 누름 무시
- 수명: `ON_PAUSE` → `stop()`, `FLAG_KEEP_SCREEN_ON`, 세로 고정

**작업:**
- [ ] `DriveSessionTest` (가상 시간): 주기 100 ms, 손 뗌 → 다음 프레임 0, 응답 누락 2회 → `Lost` + 송신 중지, 해제 요청 플래그 유지 · 만료 뒤 재요청은 팝업 필요 상태, `stop()` 우선
- [ ] 진입 거부 사유별 문구(단어): `주행 중` `오류` `비상정지` `모드` `응답 없음`

**완료 기준:** 가짜 장치로 목업 01\~07 상태 전부 재현, `DriveSessionTest` 통과, Fable 검토(`DriveSession`) 차단 지적 0건

---

### F7: AFT 튜닝 화면

**Files:**
- Create: `app/.../ui/tune/TuneScreen.kt`, `TuneViewModel.kt`
- Test: `app/src/test/kotlin/kr/agv/cfgmanager/ui/tune/TuneModelTest.kt`

**구성 (FT-40 권장안 기준):**
- FND 5글자 표시(고정폭 큰 글자, 점 · 깜박임 반영), `TX` 200 ms 폴링
- 키 줄: `MODE` `SHIFT` `UP` `DOWN` `SET` `RESET` (같은 크기), 아래 [`START` | `정지`]
- 진입 팝업, 종료 = `재부팅` 팝업 (`RB`)

**완료 기준:** 가짜 장치로 `t1` 메뉴 이동 · 값 편집 왕복, 모델 시험 통과

---

### F8: AFT 통합 · 문서 · 릴리스

**Files:**
- Modify: `app/.../ui/navigation/AppRoot.kt`, `Destinations.kt`(FT-42), `app/src/androidTest/.../ScreenshotTourTest.kt`
- Modify: `docs/DEVELOPMENT_PLAN.md`(3장 · 4장 · 5장 · 10.4절 추가), `docs/BRIDGE_CHANGE_REQUESTS.md`, `docs/DECISIONS.md`, `docs/PROGRESS.md`, `README.md`

**작업:**
- [ ] 기능 감지: 브리지 `help` 에 `agv` 없음 → 메뉴 비활성 + `브리지 0.10.0 이상`, `M ID` 시간 초과 → `메인보드 응답 없음`
- [ ] 명령이 많은 곳(상태 화면 부가 명령: 재부팅 · 튜닝 · IO)은 카테고리 드롭다운
- [ ] 라이트 · 다크 둘 다 확인, 화면 캡처 PNG (안건마다 한 장)
- [ ] `./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug`, 새 경고 0
- [ ] 버전 1.3.0 (versionCode 10300)

**완료 기준:** 빌드 · 시험 통과, 구버전 브리지 가짜 장치에서 기존 기능 무변화, 문서 갱신, 캡처 첨부

---

## 6. 하드웨어 없는 시험 길

| 대상 | 방법 | 범위 |
|---|---|---|
| DSP 코어 | `tests/run_host.ps1` (gcc + `hal/host`), `host.sci[0]` 프레임 주입 · 응답 관찰, 틱 단위 진행 | 프레임 · 관리 명령 · 원격 상태기계 · 데드맨 · 방향 전환 순서 |
| 브리지 | `tests/bridge_util` (호스트 make) | `agv` 검사 · 응답 짝 · UDP 거부 |
| AFT 로직 | `:core:test` + `FakeBridgeChannel` + `FakeAgv`, 가상 시간(`kotlinx-coroutines-test`) | 코덱 · 믹서 · 조종 루프 · 끊김 · 파라미터 · IO |
| AFT 화면 | 디버그 빌드 "가짜 브리지" + 에뮬레이터 `ScreenshotTourTest` | 목업 대조 |
| 교차 검증 | 4.4\~4.6절 벡터를 세 저장소 시험이 같은 문자열로 사용 | 규격 어긋남 조기 발견 |

- 하드웨어 없이 검증 불가: 실제 BLE 지연 · Wi-Fi 공존 영향, 바퀴 가감속 체감, 방향 전환 충격, 장애물 센서 실제 반응, EEPROM 실제 쓰기

## 7. 브리지 변경 요청 초안 (`docs/BRIDGE_CHANGE_REQUESTS.md` 추가분)

| 번호 | 제목 | 내용 | 우선 |
|---|---|---|---|
| BR-11 | `agv` 메인보드 프레임 통과 | 4.2절 규격, BLE · USB 전용, `J` · `M` 만, 응답 짝 대기, 상향 `J` · `M` 서버 전달 제외 | 높음 |
| BR-12 | 서버발 주행 프레임 차단 | `BR_T_MAIN_DOWN` 의 `J` 폐기 (범위 FT-22) | 높음 |
| BR-13 | 조종 지연 단축 | `agv J` 처리 지연 측정, 필요 시 BLE 연결 간격 요청 | 중간 |
| BR-14 | 기능 표시 | 버전 0.10.0, `help` · `stat json` 에 `agv` 지원 · 통계 | 중간 |

- 미반영 브리지에서 앱 동작: 새 메뉴 비활성, 기존 기능 그대로 (예외 없음)

## 8. 실물 시험 항목

### V1 벤치 (바퀴 띄움, 브리지 + 메인보드)

- [ ] `agv` 왕복 지연: `J` 100회 평균 · 최대, `M` 명령별
- [ ] Wi-Fi 연결 상태 · 미연결 상태 각각 지연 비교
- [ ] 진입 팝업 → 램프 깜박임 → 진입 → FND `rE` · 황색 점멸
- [ ] 스틱 전 방향: 바퀴 회전 방향 · 속도 비율 (25 · 50 · 100 %)
- [ ] 버튼 4종: 제자리 회전에서 두 바퀴 반대 회전
- [ ] 전진 최대 → 후진 최대: 방향 출력 전환 시점 (오실로스코프 또는 기록기)
- [ ] 손 뗌 · 정지 버튼 · 앱 강제 종료 · 휴대폰 블루투스 끔 · 휴대폰 비행기 모드: 각 정지까지 시간
- [ ] 장애물 입력 강제: 막힘 · 반대 방향 허용 · 해제 · 만료
- [ ] 비상정지 · 범퍼 · STOP 스위치: 원격 구동 차단
- [ ] 파라미터: 묶음 5개 값이 FND 와 일치, 쓰기 뒤 FND 재확인, 전원 재투입 뒤 유지
- [ ] BPS · OBS 자리별 값 FND 표시 일치
- [ ] IO 입력: 16 + 2 + 확장 16 하나씩 켜서 화면 위치 확인
- [ ] IO 출력 시험: 기본 8 + 확장 16, 자동 해제, 화면 이탈 해제
- [ ] 시작 · 정지 · 오류 해제: 물리 스위치와 같은 결과
- [ ] 조종 중 ACS 프레임 중계 지연 (게이트웨이 기록 대조)
- [ ] 굽기 중 `agv` 거부

### V2 실차 (저속부터)

- [ ] JSP 최저값에서 전후진 · 회전, 정지 거리 측정 (정지 버튼 · 손 뗌 · 끊김 각각)
- [ ] JSP 운용값에서 같은 측정
- [ ] 방향 반전 충격 · 흔들림
- [ ] 가이드 막대 · 편차 값이 실제 위치와 일치 (센서 16칸 · 32칸)
- [ ] 장애물 센서 실제 감지 거리에서 정지, 해제 중 속도 상한
- [ ] 10 m 이상 거리 · 차체 뒤쪽에서 BLE 끊김 빈도
- [ ] 원격 종료 뒤 자동 주행 재개 정상 (태그 · 스테이션 상태 유지)
- [ ] 튜닝 t1 · t2: 앱 키 조작으로 FND 와 같은 진행, 결과 저장 · 재부팅
- [ ] 장시간(30분) 상태 폴링 중 자동 주행 영향 없음 (스캔 초과 `LOG_OVERRUN` 0건)

## 9. 미확인 항목

| 항목 | 확인 방법 | 관련 단계 |
|---|---|---|
| F2808 플래시 · RAM 여유 (현장 · 개발 이미지) | `.map` 확인 | C1 · C6 · A1 |
| `tune_arm()` 런타임 호출 안전성 | `tune.c` · `sys.c` 부팅 분기 정독 | C5 |
| ~~시퀀스 스텝 · 태그 수 · 스테이션 · 정지 거리 값의 정확한 출처~~ | 확정 (C2, 4.7절) | C2 |
| `D.guide_pos` 단위의 mm 환산 (3.445 mm 추정, `tune.h` 주석 근거) | `guide.c` 정독 + 실차 | C4 · V2 |
| ~~램프 항목(91\~93) 저장 위치~~ | 확정: KEEP 영역 (`run.c keep_sync()`, EEPROM 아님), C3 `PW` 에서 같은 경로 | C2 |
| 수동 표 · 사이트 코드와 `UI_REMOTE` 의 상호작용 | DSP 앱 사이트 코드 | A1 |
| BLE 왕복 지연 실제 값, Wi-Fi 공존 영향 | V1 측정 | B2 · F6 |
| 브리지 설정 모드가 현장에서 항상 열리는지 (버튼 3 s · `setup on` 운용 절차) | 현장 절차 확인 | V1 |
| 브리지 `F` · `R` (버전 조회 · 업데이트 진입) 의 DSP 쪽 처리 | 코어에 구현 없음 확인, 이 계획 범위 밖 | — |
| AFT 저장소 공개 범위 (사이트 이름 수록 가능 여부) | 저장소 설정 | F8 |
| 에뮬레이터 · 실기 화면 검증 환경 | 이 PC 구성 확인 | F8 |
| 소요 시간 | 실측 자료 없음, 추정 미기재 | — |
