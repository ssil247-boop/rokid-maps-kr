package com.rokid.hud.phone

/**
 * v0.96 (#5 `v0.96-CANCEL-COMMAND-NOT-FEEDBACK-01`): **정상 파싱·적용된 음성 명령은 음성제보가 아니다** — 순수 정책.
 *
 * 발니님 지시(2027-01-01 15:47): *"음성제보시 "안내 종료","내비종료"는 음성제보가 아닌 내비게이션 길안내 종료하라는 의미임"*.
 * 발니님 추가 지시(2027-01-01 15:58): *"마찬가지 음성제보시 "제한속도 ㅇㅇ","과속카메라","신호과속카메라","신호카메라",
 *   "과속카메라 삭제","신호과속카메라 삭제","신호카메라삭제"는 제한속도 ㅇㅇ으로 조정지시,과속카메라 설치,삭제 등 지시임. 음성제보 아님"*.
 *
 *  - `"안내 종료"` · `"내비 종료"` · `"길안내 종료"`(공백·문장부호 무시)는 곧바로 길안내 종료([FieldReportCommand.CancelNavigation])로 실행한다.
 *  - `"제한속도 50"` → [FieldReportCommand.SetSpeedLimit], `"과속카메라"` / `"신호과속카메라"` / `"신호카메라"` → 카메라 등록,
 *    `"과속카메라 삭제"` / `"신호과속카메라 삭제"` / `"신호카메라 삭제"` → 카메라 삭제·억제로 **기기 안에서 즉시 실행**한다.
 *  - 이렇게 **명령으로 정상 파싱·적용된(`applied=true`) 발화는 GitHub `feedback/` 에 올리지 않는다**
 *    (버그·개선 제보 문장 = `Unknown`/`recorded_only` 는 기존대로 업로드한다).
 *    `feedback_1798782495324.json` 처럼 `command=CancelNavigation, applied=true` 로 `feedback/` 에 올라가던 것을 막는다.
 *
 * 안드로이드에 의존하지 않는다.
 */
object VoiceCancelFeedbackPolicy {

    /** 길안내 종료 명령 이름 */
    const val CANCEL_COMMAND = "CancelNavigation"

    /** 길안내 종료를 뜻하는 발화(공백 제거 후 부분 일치). `"안내 종료"`·`"내비종료"`·`"길안내 종료"` … */
    val CANCEL_PHRASES: List<String> = listOf(
        "안내종료", "내비종료", "길안내종료",
        "내비게이션종료", "안내를종료", "길안내를종료", "내비를종료", "내비게이션을종료",
        "안내취소", "내비취소", "경로취소", "길안내취소", "내비게이션취소",
        "안내그만", "내비그만", "길안내그만", "안내중지"
    )

    /** 공백·문장부호를 무시한 발화가 길안내 종료 명령인가(파서와 같은 정규화 사용). */
    fun isCancelCommand(raw: String?): Boolean =
        VoiceFieldReportParser.parse(raw.orEmpty()) is FieldReportCommand.CancelNavigation

    /**
     * 이 발화를 음성제보(로컬 저장·GitHub 업로드)로 남길 가치가 있는가.
     *  - 길안내 종료 명령은 언제나 제외
     *  - 명령으로 정상 파싱·적용된(`applied=true`) 발화도 제외 — 기기 내 명령 실행일 뿐 제보가 아니다
     *  - 버그·개선 제보(`Unknown` · 미지원 전환 등 `applied=false`)는 기존대로 기록·업로드한다
     */
    fun shouldRecord(commandName: String?, applied: Boolean): Boolean {
        if (commandName?.trim() == CANCEL_COMMAND) return false
        return !applied
    }

    /** 피드백 JSON 의 `command`·`applied` 기준 판정 — 이미 로컬에 쌓인 명령 항목도 업로드하지 않는다. */
    fun shouldUploadJson(json: String?): Boolean {
        val o = try {
            org.json.JSONObject(json.orEmpty())
        } catch (_: Exception) {
            null
        }
        val cmd = o?.optString("command", "").orEmpty()
        val applied = o?.optBoolean("applied", false) ?: false
        return shouldRecord(cmd, applied)
    }
}
