#!/bin/bash
# 개발 복원의 대상 격리·삭제 전 검증을 실제 Docker/환경 파일 없이 검사한다.
set -euo pipefail
repo="$(cd "$(dirname "$0")/../.." && pwd)"
script="$repo/infra/local/restore-snapshot.sh"
test_root=$(mktemp -d /tmp/marketry-local-restore-test.XXXXXX)
trap 'rm -rf "$test_root"' EXIT
mkdir -p "$test_root/bin" "$test_root/home"
export MOCK_ROOT="$test_root" HOME="$test_root/home"
export SNAPSHOT_FILE="$test_root/snapshot.dump"
export PATH="$test_root/bin:$PATH"
status=0
cat > "$test_root/bin/docker" <<'MOCK'
#!/bin/bash
set -euo pipefail
for name in DOCKER_HOST DOCKER_CONTEXT COMPOSE_FILE COMPOSE_PROJECT_NAME COMPOSE_PROFILES COMPOSE_ENV_FILES COMPOSE_PATH_SEPARATOR; do
  [ -z "${!name-}" ] || { echo "상속 override가 전달됨: $name" >&2; exit 88; }
done
printf '%s\n' "$*" >> "$MOCK_ROOT/trace"
[ "$1 $2" = '--context orbstack' ] || exit 88
shift 2
if [ "$1" = info ]; then [ "${MOCK_INFO_FAIL:-0}" = 0 ]; exit; fi
if [ "$1 $2 $3" = 'context inspect orbstack' ]; then
  printf '%s\n' "${MOCK_ENDPOINT:-unix://$HOME/.orbstack/run/docker.sock}"
  exit 0
fi
[ "$1 $2 $3" = 'compose --project-name marketry-local' ] || exit 88
shift 3
[ "$1" = --project-directory ] && [ "${2##*/}" = local ] || exit 88
local_dir="$2"
shift 2
[ "$1" = -f ] && [ "$2" = "$local_dir/compose.yml" ] || exit 88
shift 2
[ "$1" = --env-file ] && [ "$2" = "$local_dir/.env" ] || exit 88
shift 2
if [ "$1" = up ]; then [ "${MOCK_UP_FAIL:-0}" = 0 ]; exit; fi
[ "$1 $2 $3" = 'exec -T db' ] || exit 88
shift 3
case "$1" in
  pg_restore)
    cat > /dev/null
    if [ "${2-}" = --list ]; then [ "${MOCK_INVALID:-0}" = 0 ]; else [ "${MOCK_RESTORE_FAIL:-0}" = 0 ]; fi
    ;;
  psql)
    [[ "$*" = *'marketry_db'* ]] || exit 88
    ;;
  *) exit 88 ;;
esac
MOCK
chmod +x "$test_root/bin/docker"
# 05:00 복원은 OrbStack이 꺼져 있으면 orbctl로 켠다. 실제 OrbStack 대신 상태·켜기 호출만 기록한다.
mkdir -p "$HOME/.orbstack/bin"
cat > "$HOME/.orbstack/bin/orbctl" <<'MOCK'
#!/bin/bash
printf 'orbctl %s\n' "$*" >> "$MOCK_ROOT/trace"
case "$1" in
  status) printf '%s\n' "${MOCK_ORB_STATUS:-Running}" ;;
  start) ;;
  *) exit 88 ;;
esac
MOCK
chmod +x "$HOME/.orbstack/bin/orbctl"
run() {
  status=0
  /bin/bash "$script" > "$test_root/out" 2> "$test_root/err" || status=$?
}
new_case() {
  : > "$test_root/trace"
  printf 'mock archive\n' > "$SNAPSHOT_FILE"
  unset MOCK_ENDPOINT MOCK_UP_FAIL MOCK_INVALID MOCK_RESTORE_FAIL MOCK_ORB_STATUS MOCK_INFO_FAIL ORBSTACK_START_TIMEOUT_SECONDS ORBSTACK_POLL_SECONDS
}
no_drop() { ! grep -q 'DROP DATABASE' "$test_root/trace"; }

new_case
rm "$SNAPSHOT_FILE"
run
[ "$status" = 0 ] && [ ! -s "$test_root/trace" ]
! grep -q '^완료$' "$test_root/out"
echo 'PASS: 스냅샷 없음은 건너뛰기로 표시하고 DB 작업 0회'

new_case
export MOCK_ENDPOINT=unix:///Users/deploy/.colima/default/docker.sock
run
[ "$status" != 0 ] && no_drop
! grep -q 'compose ' "$test_root/trace"
echo 'PASS: context가 운영 소켓을 가리키면 데몬 접속·삭제 전에 차단'

new_case
export DOCKER_HOST=unix:///wrong DOCKER_CONTEXT=wrong COMPOSE_FILE=wrong
export COMPOSE_PROJECT_NAME=production COMPOSE_PROFILES=wrong COMPOSE_ENV_FILES=wrong COMPOSE_PATH_SEPARATOR=wrong
run
[ "$status" = 0 ] || { cat "$test_root/err"; exit 1; }
grep -q 'DROP DATABASE IF EXISTS marketry_db' "$test_root/trace"
grep -q -- '--single-transaction' "$test_root/trace"
grep -q '^완료$' "$test_root/out"
unset DOCKER_HOST DOCKER_CONTEXT COMPOSE_FILE COMPOSE_PROJECT_NAME COMPOSE_PROFILES COMPOSE_ENV_FILES COMPOSE_PATH_SEPARATOR
echo 'PASS: 상속 override 제거·개발 context/파일/프로젝트 고정·트랜잭션 복원'

new_case
export MOCK_UP_FAIL=1
run
[ "$status" != 0 ] && no_drop
echo 'PASS: 개발 DB 기동 실패 시 삭제하지 않음'

new_case
export MOCK_INVALID=1
run
[ "$status" != 0 ] && no_drop
echo 'PASS: 손상된 덤프는 기존 개발 DB 삭제 전에 거부'

new_case
export MOCK_RESTORE_FAIL=1
run
[ "$status" != 0 ]
! grep -q '^완료$' "$test_root/out"
echo 'PASS: 복원 실패를 성공으로 기록하지 않음'

new_case
run
[ "$status" = 0 ] && ! grep -q '^orbctl start' "$test_root/trace"
echo 'PASS: OrbStack이 켜져 있으면 다시 켜지 않음'

new_case
export MOCK_ORB_STATUS=Stopped
run
[ "$status" = 0 ] || { cat "$test_root/err"; exit 1; }
grep -q '^orbctl start' "$test_root/trace" && grep -q 'DROP DATABASE IF EXISTS marketry_db' "$test_root/trace"
echo 'PASS: OrbStack이 꺼져 있으면 켜고 복원'

new_case
export MOCK_ORB_STATUS=Stopped MOCK_INFO_FAIL=1 ORBSTACK_START_TIMEOUT_SECONDS=0
run
[ "$status" != 0 ] && no_drop
! grep -q '^완료$' "$test_root/out"
echo 'PASS: OrbStack이 준비되지 않으면 기존 개발 DB를 지우지 않음'
echo '9개 개발 스냅샷 복원 회귀 검사 통과'

# 기본 경로가 서로 달라지면 별도로 지정한 SNAPSHOT_FILE 테스트만으로는 발견할 수 없다.
backup="$repo/infra/prod/backup.sh"
backup_dir=$(sed -n 's/^SNAPSHOT_DIR="${MARKETRY_SNAPSHOT_DIR:-\(.*\)}"$/\1/p' "$backup")
restore_path=$(sed -n 's/^SNAPSHOT="${SNAPSHOT_FILE:-\(.*\)}"$/\1/p' "$script")
[ -n "$backup_dir" ] && [ "$restore_path" = "$backup_dir/latest.dump" ]
echo 'PASS: 백업과 복원의 기본 스냅샷 경로가 일치'

# 운영 경로·Docker를 사용하지 않고 스냅샷 생성 함수의 실패 처리를 검사한다.
awk '/^make_snapshot\(\) \{/{copy=1} copy{print} copy && /^\}$/{exit}' "$backup" > "$test_root/snapshot-function.sh"
[ -s "$test_root/snapshot-function.sh" ]
source "$test_root/snapshot-function.sh"
SNAPSHOT_DIR="$test_root/snapshot-dir"
SNAPSHOT_DB=mock_snapshot
mkdir -p "$SNAPSHOT_DIR"
log() { printf '%s\n' "$*"; }
drop_snapshot_db() { printf 'drop\n' >> "$test_root/drops"; }
docker() {
  case "$*" in
    *pg_dump*) printf 'mock archive\n' ;;
    *pg_restore*|*psql*) cat > /dev/null ;;
    *) echo '예상하지 못한 Docker 명령' >&2; return 1 ;;
  esac
}
chmod() {
  if [ "${FAIL_DIR_CHMOD:-0}" = 1 ] && [ "$1" = 755 ]; then return 1; fi
  if [ "${FAIL_CHMOD:-0}" = 1 ] && [ "$1" = 644 ]; then return 1; fi
  command chmod "$@"
}
mv() {
  if [ "${FAIL_MV:-0}" = 1 ]; then return 1; fi
  command mv "$@"
}
for failure in none directory chmod mv; do
  printf 'old archive\n' > "$SNAPSHOT_DIR/latest.dump"
  : > "$test_root/drops"
  unset FAIL_DIR_CHMOD FAIL_CHMOD FAIL_MV
  [ "$failure" != directory ] || export FAIL_DIR_CHMOD=1
  [ "$failure" != chmod ] || export FAIL_CHMOD=1
  [ "$failure" != mv ] || export FAIL_MV=1
  status=0
  make_snapshot > "$test_root/snapshot-out" 2>&1 || status=$?
  if [ "$failure" = none ]; then
    [ "$status" = 0 ]
    grep -q '^개발용 스냅샷 완료:' "$test_root/snapshot-out"
    grep -q '^mock archive$' "$SNAPSHOT_DIR/latest.dump"
  else
    [ "$status" != 0 ]
    ! grep -q '^개발용 스냅샷 완료:' "$test_root/snapshot-out"
    grep -q '^old archive$' "$SNAPSHOT_DIR/latest.dump"
    [ ! -e "$SNAPSHOT_DIR/latest.dump.tmp" ]
  fi
  if [ "$failure" = directory ]; then
    [ ! -s "$test_root/drops" ]
  else
    [ "$(wc -l < "$test_root/drops" | tr -d ' ')" = 2 ]
  fi
  echo "PASS: 스냅샷 파일 교체 $failure"
done
