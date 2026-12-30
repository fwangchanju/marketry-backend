#!/bin/bash
# 일일 백업의 단계별 실패 알림을 실제 Docker·R2·텔레그램·환경 파일 없이 검사한다.
set -euo pipefail
repo="$(cd "$(dirname "$0")/../.." && pwd)"
script="$repo/infra/prod/backup.sh"
test_root=$(mktemp -d /tmp/marketry-backup-test.XXXXXX)
trap 'rm -rf "$test_root"' EXIT
export MOCK_ROOT="$test_root" HOME="$test_root/home"
export MARKETRY_ENV_FILE="$test_root/test.env" MARKETRY_SNAPSHOT_DIR="$test_root/snapshot"
bin="$HOME/Optional/bin"
mkdir -p "$bin"

# backup.sh가 PATH 맨 앞에 두는 폴더라 실제 명령 대신 아래 모조가 불린다.
cat > "$bin/docker" <<'MOCK'
#!/bin/bash
[ "$1" = exec ] || exit 88
case "$*" in
  *'pg_dump -U marketry -Fc marketry_db'*) [ "${MOCK_DUMP_FAIL:-0}" = 0 ] || exit 1; echo dump ;;
  *pg_dump*) echo dump ;;
  *pg_restore*) cat > /dev/null; [ "${MOCK_RESTORE_FAIL:-0}" = 0 ] ;;
  *' -i '*psql*) cat > /dev/null ;;
  *psql*) ;;
  *) exit 88 ;;
esac
MOCK
cat > "$bin/curl" <<'MOCK'
#!/bin/bash
printf '%s\n' "$*" >> "$MOCK_ROOT/curl-args"
cat >> "$MOCK_ROOT/curl-config"
[ "${MOCK_CURL_FAIL:-0}" = 0 ]
MOCK
chmod +x "$bin/docker" "$bin/curl"

write_rclone() {
  printf '#!/bin/bash\n[ "${MOCK_UPLOAD_FAIL:-0}" = 0 ]\n' > "$bin/rclone"
  chmod +x "$bin/rclone"
}
new_case() {
  rm -f "$test_root"/curl-* "$test_root/out"
  : > "$test_root/curl-args"
  unset MOCK_DUMP_FAIL MOCK_RESTORE_FAIL MOCK_UPLOAD_FAIL MOCK_CURL_FAIL
  write_rclone
  cat > "$MARKETRY_ENV_FILE" <<'ENV'
TELEGRAM_BOT_TOKEN=123:MOCKTOKEN
DEVELOPER_CHAT_ID=111, 222
R2_ENDPOINT=https://r2.invalid
R2_BUCKET=bucket
R2_ACCESS_KEY_ID=key
R2_SECRET_ACCESS_KEY="secret"
ENV
}
run() {
  status=0
  /bin/bash "$script" > "$test_root/out" 2>&1 || status=$?
}
fail() { echo "FAIL: $1"; cat "$test_root/out" "$test_root/curl-args"; exit 1; }
sent() { grep -c 'chat_id=' "$test_root/curl-args" || true; }

new_case
run
[ "$status" = 0 ] && [ "$(sent)" = 0 ] && [ -s "$MARKETRY_SNAPSHOT_DIR/latest.dump" ] || fail '정상'
echo 'PASS: 모두 성공하면 알리지 않음'

new_case
export MOCK_DUMP_FAIL=1
run
[ "$status" = 1 ] && [ "$(sent)" = 2 ] || fail '덤프 실패'
grep -q 'chat_id=111 ' "$test_root/curl-args" && grep -q 'chat_id=222 ' "$test_root/curl-args" || fail '받는 사람'
grep -q -- '- 일일 덤프' "$test_root/curl-args" || fail '덤프 문구'
echo 'PASS: 덤프가 실패하면 모든 개발자에게 알림'

grep -q '123:MOCKTOKEN' "$test_root/curl-config" || fail '토큰 전달'
! grep -q 'MOCKTOKEN' "$test_root/curl-args" "$test_root/out" || fail '토큰 노출'
echo 'PASS: 토큰은 명령 인자와 로그에 남지 않음'

new_case
export MOCK_UPLOAD_FAIL=1 MOCK_RESTORE_FAIL=1
run
[ "$status" = 1 ] && [ "$(sent)" = 2 ] || fail '업로드·스냅샷 실패'
grep -q -- '- 외부 저장소' "$test_root/curl-args" && grep -q -- '- 개발용 스냅샷' "$test_root/curl-args" || fail '여러 단계 문구'
echo 'PASS: 여러 단계가 실패해도 한 메시지로 알림'

new_case
sed -i.bak 's/^R2_BUCKET=.*/R2_BUCKET=/' "$MARKETRY_ENV_FILE"
run
[ "$status" = 1 ] && [ "$(sent)" = 2 ] || fail 'R2 일부 설정'
new_case
rm "$bin/rclone"
run
[ "$status" = 1 ] && [ "$(sent)" = 2 ] || fail 'rclone 없음'
echo 'PASS: R2 설정 일부나 도구가 없으면 실패로 알림'

new_case
sed -i.bak '/^R2_/d' "$MARKETRY_ENV_FILE"
run
[ "$status" = 0 ] && [ "$(sent)" = 0 ] || fail 'R2 미사용'
echo 'PASS: R2를 쓰지 않는 구성은 건너뛰고 알리지 않음'

new_case
export MOCK_DUMP_FAIL=1 MOCK_CURL_FAIL=1
run
[ "$status" = 1 ] && grep -q '실패 알림 발송 실패' "$test_root/out" || fail '알림 실패'
new_case
export MOCK_DUMP_FAIL=1
sed -i.bak '/^TELEGRAM_/d' "$MARKETRY_ENV_FILE"
run
[ "$status" = 1 ] && [ "$(sent)" = 0 ] && grep -q '실패 알림 건너뜀' "$test_root/out" || fail '텔레그램 설정 없음'
echo 'PASS: 알림을 못 보내도 백업 결과는 그대로'
