#!/usr/bin/env bash
# v0.95 (#6 PERSONAL-API-KEY-NOTICE-AND-ODSAY-FIRST-01): 공유 빌드 무키 검증 스크립트
#
# 공유용 APK 에는 제작자(개인) API 키가 절대 포함되지 않아야 한다.
#  1) local.properties 에 sdk.dir 외의 키 항목이 없는지 확인
#  2) APK(폰·안경) 안에 개인 키 형태의 문자열(서비스별 키 패턴)이 0건인지 확인
#  3) 소스에 키를 하드코딩한 흔적(BuildConfig 외 리터럴 키)이 없는지 확인
#
# 사용: tools/verify_shared_no_keys.sh [apk1.apk apk2.apk ...]
# 종료 코드 0 = 무키 검증 통과, 1 = 키 흔적 발견.
set -u
cd "$(dirname "$0")/.." || exit 1
fail=0

echo "== 1) local.properties 키 항목 검사 =="
if [ -f local.properties ]; then
  extra=$(grep -v '^[[:space:]]*#' local.properties | grep -v '^[[:space:]]*$' | grep -v '^sdk\.dir=' || true)
  if [ -n "$extra" ]; then
    echo "FAIL: local.properties 에 sdk.dir 외 항목이 있습니다(개인 키 혼입 위험):"
    echo "$extra" | sed -E 's/=.*/=<redacted>/'
    fail=1
  else
    echo "OK: local.properties 는 sdk.dir 만 포함"
  fi
else
  echo "SKIP: local.properties 없음"
fi

echo "== 2) APK 바이너리 키 패턴 검사 =="
KEY_PATTERNS='AIza[0-9A-Za-z_-]{30,}|KakaoAK[0-9a-fA-F]{16,}|[0-9a-fA-F]{32}'
for apk in "$@"; do
  [ -f "$apk" ] || { echo "SKIP(없음): $apk"; continue; }
  tmp=$(mktemp -d)
  unzip -qq -o "$apk" 'classes*.dex' -d "$tmp" 2>/dev/null || true
  hit=$(strings $(find "$tmp" -name 'classes*.dex') 2>/dev/null | grep -E "$KEY_PATTERNS" | grep -v '0\{32\}' | head -5 || true)
  rm -rf "$tmp"
  if [ -n "$hit" ]; then
    echo "FAIL: $apk 안에 키 형태 문자열 발견($(echo "$hit" | wc -l)건)"
    fail=1
  else
    echo "OK: $apk 키 형태 문자열 0건"
  fi
done

echo "== 3) 소스 하드코딩 키 검사 =="
hard=$(grep -rnE '(tmapKey|odsayKey|googleKey|kakaoRestKey|naverClientSecret)[[:space:]]*=[[:space:]]*"[A-Za-z0-9_-]{16,}"' phone/src/main shared/src/main glasses/src/main 2>/dev/null | head -5 || true)
if [ -n "$hard" ]; then
  echo "FAIL: 소스에 API 키 리터럴로 보이는 값이 있습니다:"
  echo "$hard"
  fail=1
else
  echo "OK: 소스에 API 키 리터럴 0건"
fi

if [ "$fail" -ne 0 ]; then
  echo "RESULT: 무키 검증 실패"
  exit 1
fi
echo "RESULT: 무키 검증 통과"
