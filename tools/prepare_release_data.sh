#!/bin/bash
# Balni 내비 v5.8 (9) — 펌업 빌드 전 데이터 동기화 단계.
#   1) GitHub 의 승인된 제한속도 정정 이슈 → phone/src/main/assets/approved_speed_limits.json
#   2) 실패(오프라인·gh 미인증)해도 기존 자산을 그대로 두고 빌드는 계속한다(--best-effort).
# 사용 예: tools/prepare_release_data.sh && ./gradlew :phone:assembleDebug :glasses:assembleDebug
set -u
cd "$(dirname "$0")/.." || exit 1
python3 tools/sync_approved_road_reports.py --best-effort "$@"
